"""What the voice agent can do. Arguments are validated here and every booking rule is enforced by
the same services the API uses, so the model can only ask for things, never decide they happened."""

import logging
import uuid
from collections.abc import Awaitable, Callable
from dataclasses import dataclass, field
from datetime import UTC, date, datetime, timedelta
from typing import Annotated, Literal
from zoneinfo import ZoneInfo

from anthropic import transform_schema
from pydantic import (
    BaseModel,
    BeforeValidator,
    ConfigDict,
    EmailStr,
    Field,
    TypeAdapter,
    ValidationError,
)
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from app.core.errors import AppError, NotFoundError
from app.models import AgentConfig, Appointment, Business, Call, CallAction, Customer, Service
from app.repositories.base import TenantRepository
from app.services.booking import ACTIVE, BookingService
from app.services.calls import announce_call
from app.services.customers import CustomerService
from app.services.notifications import notify

logger = logging.getLogger(__name__)


CHANGES = {"book_appointment": "book", "move_appointment": "move", "cancel_appointment": "cancel"}


@dataclass
class ToolContext:
    """State for one call. The model never sees or supplies any of it."""

    sessions: async_sessionmaker[AsyncSession]
    business_id: uuid.UUID
    call_id: uuid.UUID
    customer_id: uuid.UUID | None
    language: str
    languages: tuple[str, ...] = ("en", "sw")
    turn: int = 0  # Goes up each time the caller speaks.
    next_step: Literal["transfer", "hang_up"] | None = None
    # Booking changes saved in this call, and whether the latest one asked for is still unsaved.
    saved: set[str] = field(default_factory=set)
    unsaved: bool = False
    _proposal: tuple | None = field(default=None, repr=False)
    _proposed_on: int = -1

    def can_claim(self) -> set[str]:
        """The changes the agent may truthfully tell the caller about."""
        return set() if self.unsaved else self.saved

    def track(self, tool: str, result: dict) -> None:
        if tool in CHANGES:
            self.unsaved = result.get("status") != "done"
            if not self.unsaved:
                self.saved.add(CHANGES[tool])
        elif result.get("upcoming"):
            self.unsaved = False
            self.saved.add("book")  # They do have a booking, from an earlier call.

    def confirmed(self, *action: object) -> bool:
        """True once the caller has spoken since this exact action was first proposed.

        This makes the read-back a rule of the system and not just a line in the prompt: the model
        cannot propose and commit in the same breath, or change a detail after the caller agreed.
        """
        if self._proposal == action and self.turn > self._proposed_on:
            self._proposal = None
            return True
        if self._proposal != action:
            self._proposal, self._proposed_on = action, self.turn
        return False


class Args(BaseModel):
    model_config = ConfigDict(extra="forbid")


def blank_to_none(value: object) -> object:
    """Smaller models write the word "null" where they should send an actual null."""
    is_blank = isinstance(value, str) and value.strip().lower() in ("", "null", "none")
    return None if is_blank else value


def without_placeholder(value: object) -> object:
    """They also write "<caller's phone number>". With no digits it is not a number, so the call's
    own number is used, or the caller is asked if that is hidden."""
    return value if isinstance(value, str) and any(map(str.isdigit, value)) else None


OptionalText = Annotated[str | None, BeforeValidator(blank_to_none)]
OptionalPhone = Annotated[str | None, BeforeValidator(without_placeholder)]


class CheckAvailability(Args):
    service: str = Field(description="Service name as listed in the business details")
    day: str = Field(description="Date as YYYY-MM-DD")


class BookAppointment(Args):
    service: str = Field(description="Service name as listed in the business details")
    starts_at: str = Field(description="Local start time as YYYY-MM-DDTHH:MM")
    customer_name: str
    phone: OptionalPhone = Field(
        description="Only if the caller's number is hidden or they gave another one, else null"
    )


class NoArgs(Args):
    pass


class MoveAppointment(Args):
    appointment_id: str = Field(description="Id from find_my_appointments")
    starts_at: str = Field(description="New local start time as YYYY-MM-DDTHH:MM")


class CancelAppointment(Args):
    appointment_id: str = Field(description="Id from find_my_appointments")


class SaveCustomerDetails(Args):
    name: OptionalText
    email: OptionalText
    note: OptionalText = Field(description="Something the business should remember, else null")


class SwitchLanguage(Args):
    language: Literal["en", "sw"] = Field(description="en for English, sw for Kiswahili")


class Escalate(Args):
    reason: str = Field(description="One sentence in English on what the caller needs")


def parse_day(value: str) -> date:
    try:
        return date.fromisoformat(value)
    except ValueError as exc:
        raise AppError("Give the date as YYYY-MM-DD.", code="invalid_date") from exc


def parse_start(value: str, tz: ZoneInfo) -> datetime:
    try:
        start = datetime.fromisoformat(value)
    except ValueError as exc:
        raise AppError("Give the time as YYYY-MM-DDTHH:MM.", code="invalid_time") from exc
    return start.replace(tzinfo=tz) if start.tzinfo is None else start.astimezone(tz)


def parse_id(value: str) -> uuid.UUID:
    try:
        return uuid.UUID(value)
    except ValueError as exc:
        raise NotFoundError("Appointment not found. Use find_my_appointments.") from exc


async def find_service(booking: BookingService, name: str) -> Service:
    services = await booking.services.all(Service.active)
    for service in services:
        if service.name.casefold() == name.strip().casefold():
            return service
    raise NotFoundError("No such service. Choose from: " + ", ".join(s.name for s in services))


async def find_own_appointment(booking: BookingService, ctx: ToolContext, id_: str) -> Appointment:
    appointment = await booking.repo.get(parse_id(id_))
    if ctx.customer_id is None or appointment.customer_id != ctx.customer_id:
        raise NotFoundError("Appointment not found. Use find_my_appointments.")
    return appointment


def describe(appointment: Appointment, tz: ZoneInfo) -> dict:
    return {
        "appointment_id": str(appointment.id),
        "service": appointment.service.name,
        "starts_at": f"{appointment.starts_at.astimezone(tz):%A %d %B %Y, %H:%M}",
        "status": appointment.status,
    }


async def check_availability(
    ctx: ToolContext, session: AsyncSession, business: Business, args: CheckAvailability
) -> dict:
    booking = BookingService(session, business)
    service = await find_service(booking, args.service)
    day = parse_day(args.day)
    slots = await booking.available_slots(service, day)
    result: dict = {"day": f"{day:%A %d %B %Y}", "free_start_times": [f"{s:%H:%M}" for s in slots]}
    if not slots:
        # Saves the model from trying one day after another while the caller waits.
        for offset in range(1, 15):
            later = day + timedelta(days=offset)
            if slots := await booking.available_slots(service, later):
                result["next_day_with_space"] = f"{later:%A} {later.isoformat()}"
                result["times_that_day"] = [f"{s:%H:%M}" for s in slots]
                break
    return result


async def book_appointment(
    ctx: ToolContext, session: AsyncSession, business: Business, args: BookAppointment
) -> dict:
    booking = BookingService(session, business)
    service = await find_service(booking, args.service)
    starts_at = parse_start(args.starts_at, booking.tz)
    name = args.customer_name.strip()[:120]
    if not name:
        raise AppError("Ask for the caller's name first.", code="name_required")
    customers = CustomerService(session, business)
    phone = customers.phone(args.phone) if args.phone else None
    if phone is None and ctx.customer_id is None:
        raise AppError("Ask for a phone number first.", code="phone_required")

    await booking.check_slot(service, starts_at)
    if not ctx.confirmed("book", service.id, starts_at, name.casefold(), phone):
        return {
            "status": "confirmation_required",
            "service": service.name,
            "starts_at": f"{starts_at:%A %d %B %Y, %H:%M}",
            "customer_name": name,
            "next": "Read these details back and ask if they are right. You already have the phone "
            "number, so do not ask for it. After a yes, call book_appointment again.",
        }
    if phone:
        customer = await customers.get_or_create(phone)
    else:
        customer = await customers.repo.get(ctx.customer_id)
    notes = ""
    if not customer.name:
        customer.name = name
    elif customer.name.casefold() != name.casefold():
        notes = f"Booked for {name}"  # A shared phone. Keep the name already on record.
    appointment = await booking.book(
        customer=customer,
        service=service,
        starts_at=starts_at,
        source="agent",
        call_id=ctx.call_id,
        notes=notes,
    )
    booked = describe(appointment, booking.tz)
    del booked["appointment_id"]  # The model reads it aloud. find_my_appointments has it.
    return {"status": "done", "appointment": booked}


async def find_my_appointments(
    ctx: ToolContext, session: AsyncSession, business: Business, args: NoArgs
) -> dict:
    if ctx.customer_id is None:
        raise AppError(
            "The caller's number is hidden, so their bookings cannot be looked up.",
            code="caller_unknown",
        )
    booking = BookingService(session, business)
    appointments = await booking.repo.all(
        Appointment.customer_id == ctx.customer_id,
        Appointment.status.in_(ACTIVE),
        Appointment.starts_at > datetime.now(UTC),
        order_by=Appointment.starts_at,
    )
    return {"upcoming": [describe(a, booking.tz) for a in appointments[:5]]}


async def move_appointment(
    ctx: ToolContext, session: AsyncSession, business: Business, args: MoveAppointment
) -> dict:
    booking = BookingService(session, business)
    appointment = await find_own_appointment(booking, ctx, args.appointment_id)
    starts_at = parse_start(args.starts_at, booking.tz)
    await booking.check_slot(appointment.service, starts_at, exclude=appointment.id)
    if not ctx.confirmed("move", appointment.id, starts_at):
        return {
            "status": "confirmation_required",
            "from": describe(appointment, booking.tz),
            "to": f"{starts_at:%A %d %B %Y, %H:%M}",
        }
    moved = await booking.update(appointment.id, starts_at=starts_at)
    return {"status": "done", "appointment": describe(moved, booking.tz)}


async def cancel_appointment(
    ctx: ToolContext, session: AsyncSession, business: Business, args: CancelAppointment
) -> dict:
    booking = BookingService(session, business)
    appointment = await find_own_appointment(booking, ctx, args.appointment_id)
    if not ctx.confirmed("cancel", appointment.id):
        return {"status": "confirmation_required", "cancel": describe(appointment, booking.tz)}
    cancelled = await booking.update(appointment.id, status="cancelled")
    return {"status": "done", "appointment": describe(cancelled, booking.tz)}


async def save_customer_details(
    ctx: ToolContext, session: AsyncSession, business: Business, args: SaveCustomerDetails
) -> dict:
    if ctx.customer_id is None:
        raise AppError(
            "The caller's number is hidden, so there is no record to update.",
            code="caller_unknown",
        )
    customer = await TenantRepository(session, business.id, Customer).get(ctx.customer_id)
    if args.name and args.name.strip():
        customer.name = args.name.strip()[:120]
    if args.email:
        try:
            customer.email = TypeAdapter(EmailStr).validate_python(args.email.strip())
        except ValidationError as exc:
            raise AppError("That email address is not valid.", code="invalid_email") from exc
    if args.note and args.note.strip():
        customer.notes = f"{customer.notes}\n{args.note.strip()[:500]}".strip()[-5000:]
    return {"status": "done"}


async def switch_language(
    ctx: ToolContext, session: AsyncSession, business: Business, args: SwitchLanguage
) -> dict:
    if args.language not in ctx.languages:
        raise AppError("That language is not available on this line.", code="language_unavailable")
    call = await session.get_one(Call, ctx.call_id)
    call.language = args.language
    if ctx.customer_id:
        customer = await session.get_one(Customer, ctx.customer_id)
        customer.language = args.language
    announce_call(session, call)
    ctx.language = args.language
    return {"status": "done", "active_language": args.language}


async def escalate_to_human(
    ctx: ToolContext, session: AsyncSession, business: Business, args: Escalate
) -> dict:
    call = await session.get_one(Call, ctx.call_id)
    call.status = "escalated"
    call.escalation_reason = args.reason[:1000]
    notify(
        session,
        business.id,
        "escalation",
        "A caller needs a person",
        f"{call.from_number}: {call.escalation_reason}",
        call_id=call.id,
    )
    announce_call(session, call)
    agent = await session.get_one(AgentConfig, business.id)
    if agent.escalation_phone:
        ctx.next_step = "transfer"
        return {"status": "done", "transfer": "The caller is being connected now."}
    return {
        "status": "done",
        "transfer": "Nobody can take the call now. The team has been told and will call back.",
    }


async def end_call(
    ctx: ToolContext, session: AsyncSession, business: Business, args: NoArgs
) -> dict:
    ctx.next_step = "hang_up"
    return {"status": "done"}


@dataclass(frozen=True)
class Tool:
    description: str
    args: type[Args]
    run: Callable[..., Awaitable[dict]]


TOOLS: dict[str, Tool] = {
    "check_availability": Tool(
        "List the free start times for a service on one day. Use it before offering any time.",
        CheckAvailability,
        check_availability,
    ),
    "book_appointment": Tool(
        "Book an appointment. The first call checks the time and returns confirmation_required; "
        "call again with the same details after the caller agrees.",
        BookAppointment,
        book_appointment,
    ),
    "find_my_appointments": Tool(
        "List the caller's own upcoming appointments. Use it before moving or cancelling one.",
        NoArgs,
        find_my_appointments,
    ),
    "move_appointment": Tool(
        "Move one of the caller's appointments. Works in the same two steps as booking.",
        MoveAppointment,
        move_appointment,
    ),
    "cancel_appointment": Tool(
        "Cancel one of the caller's appointments. Works in the same two steps as booking.",
        CancelAppointment,
        cancel_appointment,
    ),
    "save_customer_details": Tool(
        "Save the caller's name, email, or a note such as a message for the team.",
        SaveCustomerDetails,
        save_customer_details,
    ),
    "switch_language": Tool(
        "Change the language you hear and speak. Call it before replying in the other language.",
        SwitchLanguage,
        switch_language,
    ),
    "escalate_to_human": Tool(
        "Pass the caller to a person, or leave the team an urgent message if nobody is free.",
        Escalate,
        escalate_to_human,
    ),
    "end_call": Tool(
        "Hang up. Say goodbye in the same reply, before calling this.", NoArgs, end_call
    ),
}

TOOL_DEFINITIONS = [
    {
        "name": name,
        "description": tool.description,
        "strict": True,
        "input_schema": transform_schema(tool.args),
    }
    for name, tool in TOOLS.items()
]


async def run_tool(ctx: ToolContext, name: str, raw: object) -> dict:
    """Run one tool in its own transaction. Failures come back as data the model can explain."""
    tool = TOOLS.get(name)
    if tool is None:
        return {"error": "unknown_tool"}
    try:
        args = tool.args.model_validate(raw)
    except ValidationError as exc:
        fields = ", ".join(".".join(map(str, e["loc"])) for e in exc.errors())
        result = {"error": "invalid_arguments", "message": f"Check these fields: {fields}"}
        ctx.track(name, result)
        return result

    try:
        async with ctx.sessions() as session:
            business = await session.get_one(Business, ctx.business_id)
            result = await tool.run(ctx, session, business, args)
            await session.commit()
    except AppError as exc:
        result = {"error": exc.code, "message": exc.message}
    except Exception:
        logger.exception("Tool %s failed on call %s", name, ctx.call_id)
        result = {"error": "internal", "message": "That did not work. Nothing was changed."}

    ctx.track(name, result)
    if result.get("status") != "confirmation_required":  # A proposal is not an action yet.
        try:
            async with ctx.sessions() as session:
                session.add(
                    CallAction(
                        call_id=ctx.call_id,
                        tool=name,
                        arguments=args.model_dump(mode="json"),
                        result=result,
                        succeeded="error" not in result,
                    )
                )
                await session.commit()
        except Exception:
            # The action itself is settled, so a lost log entry must not reach the caller.
            logger.exception("Could not log tool %s on call %s", name, ctx.call_id)
    return result
