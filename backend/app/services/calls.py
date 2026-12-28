import uuid
from datetime import UTC, datetime

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import AsyncSession

from app.models import Business, Call
from app.services.customers import CustomerService
from app.services.events import queue_event
from app.services.notifications import notify


def announce_call(session: AsyncSession, call: Call) -> None:
    queue_event(
        session, call.business_id, "call.updated", {"id": str(call.id), "status": call.status}
    )


async def start_call(
    session: AsyncSession, business: Business, *, sid: str, from_number: str, language: str
) -> Call:
    """Record an incoming call. Twilio retries webhooks, so the same SID returns the same call."""
    existing = await session.scalar(select(Call).where(Call.twilio_call_sid == sid))
    if existing:
        return existing
    customer = None
    if from_number.startswith("+"):  # Withheld numbers arrive as words such as "anonymous".
        customer = await CustomerService(session, business).get_or_create(from_number)
    call = Call(
        business_id=business.id,
        customer_id=customer.id if customer else None,
        twilio_call_sid=sid,
        from_number=from_number,
        to_number=business.twilio_number or "",
        language=language,
        started_at=datetime.now(UTC),
    )
    session.add(call)
    await session.flush()
    announce_call(session, call)
    return call


async def finish_call(session: AsyncSession, call_id: uuid.UUID, status: str) -> bool:
    """Close a call once. Several Twilio callbacks race to do this and only the first one counts."""
    now = datetime.now(UTC)
    call = await session.scalar(
        update(Call)
        .where(Call.id == call_id, Call.ended_at.is_(None))
        .values(ended_at=now)
        .returning(Call)
        .execution_options(populate_existing=True)
    )
    if call is None:
        return False
    if call.status == "in_progress":  # An escalated call stays marked as escalated.
        call.status = status
    call.duration_seconds = max(0, int((now - call.started_at).total_seconds()))
    if call.status in ("missed", "failed"):
        title = "Missed call" if call.status == "missed" else "Call dropped"
        business = await session.get_one(Business, call.business_id)
        notify(session, business, "missed_call", title, call.from_number, call_id=call.id)
    announce_call(session, call)
    return True
