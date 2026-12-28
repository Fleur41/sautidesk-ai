"""Appointment rules. The API and the voice agent both book through here, so neither can bypass
opening hours or double-book."""

import uuid
from datetime import UTC, date, datetime, timedelta
from zoneinfo import ZoneInfo

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import AppError, ConflictError
from app.models import Appointment, Business, Customer, OperatingHours, Service
from app.repositories.base import TenantRepository
from app.services.events import queue_event
from app.services.notifications import notify

ACTIVE = ("pending", "confirmed")
TRANSITIONS = {
    "pending": {"confirmed", "cancelled"},
    "confirmed": {"pending", "completed", "cancelled", "no_show"},
}
MAX_DAYS_AHEAD = 180


class SlotUnavailableError(ConflictError):
    code = "slot_unavailable"


class BookingService:
    def __init__(self, session: AsyncSession, business: Business):
        self.session = session
        self.business = business
        self.tz = ZoneInfo(business.timezone)
        self.repo = TenantRepository(session, business.id, Appointment)
        self.services = TenantRepository(session, business.id, Service)

    async def available_slots(
        self, service: Service, day: date, *, exclude: uuid.UUID | None = None
    ) -> list[datetime]:
        now = datetime.now(UTC)
        today = now.astimezone(self.tz).date()
        if not today <= day <= today + timedelta(days=MAX_DAYS_AHEAD):
            return []
        intervals = await self._opening_intervals(day)
        if not intervals:
            return []
        booked = await self._booked_between(intervals[0][0], intervals[-1][1], exclude)
        length = timedelta(minutes=service.duration_minutes)
        step = timedelta(minutes=self.business.slot_minutes)
        slots = []
        for opens, closes in intervals:
            start = opens
            while start + length <= closes:
                if start > now and self._has_room(start, start + length, booked):
                    slots.append(start.astimezone(self.tz))
                start += step
        return slots

    async def book(
        self,
        *,
        customer: Customer,
        service: Service,
        starts_at: datetime,
        status: str = "confirmed",
        source: str = "staff",
        call_id: uuid.UUID | None = None,
        notes: str = "",
    ) -> Appointment:
        if not service.active:
            raise AppError("This service is no longer offered.", code="service_inactive")
        await self._lock_calendar()
        ends_at = await self.check_slot(service, starts_at)
        appointment = await self.repo.add(
            customer_id=customer.id,
            service_id=service.id,
            call_id=call_id,
            starts_at=starts_at,
            ends_at=ends_at,
            status=status,
            source=source,
            notes=notes,
        )
        await self.session.refresh(appointment)
        self._announce(appointment, "appointment_created", "New appointment")
        return appointment

    async def update(
        self,
        id_: uuid.UUID,
        *,
        service_id: uuid.UUID | None = None,
        starts_at: datetime | None = None,
        status: str | None = None,
        notes: str | None = None,
        expected_updated_at: datetime | None = None,
    ) -> Appointment:
        await self._lock_calendar()
        appointment = await self.repo.get(id_)
        # Read again under the lock: the row may already have been loaded in this session.
        await self.session.refresh(appointment)
        if expected_updated_at and appointment.updated_at != expected_updated_at:
            raise ConflictError(
                "This appointment changed since you last loaded it.", code="stale_record"
            )

        if status and status != appointment.status:
            if status not in TRANSITIONS.get(appointment.status, set()):
                raise ConflictError(
                    f"A {appointment.status} appointment cannot become {status}.",
                    code="invalid_transition",
                )
            appointment.status = status

        service = await self.services.get(service_id or appointment.service_id)
        new_start = starts_at or appointment.starts_at
        moved = new_start != appointment.starts_at or service.id != appointment.service_id
        if moved:
            if appointment.status not in ACTIVE:
                raise ConflictError(
                    f"A {appointment.status} appointment cannot be moved.",
                    code="invalid_transition",
                )
            appointment.ends_at = await self.check_slot(service, new_start, exclude=id_)
            appointment.starts_at = new_start
            appointment.service_id = service.id
            appointment.reminded_at = None
        if notes is not None:
            appointment.notes = notes

        await self.session.flush()
        await self.session.refresh(appointment)
        if appointment.status == "cancelled" and status == "cancelled":
            self._announce(appointment, "appointment_cancelled", "Appointment cancelled")
        elif moved:
            self._announce(appointment, "appointment_changed", "Appointment moved")
        else:
            queue_event(
                self.session, self.business.id, "appointment.updated", {"id": str(appointment.id)}
            )
        return appointment

    async def _lock_calendar(self) -> None:
        """Take bookings for this business one at a time until the transaction ends.

        Without it, two callers could both see the last free slot and both take it.
        """
        await self.session.execute(
            select(Business.id).where(Business.id == self.business.id).with_for_update()
        )

    async def check_slot(
        self, service: Service, starts_at: datetime, exclude: uuid.UUID | None = None
    ) -> datetime:
        now = datetime.now(UTC)
        ends_at = starts_at + timedelta(minutes=service.duration_minutes)
        if starts_at <= now:
            raise SlotUnavailableError("That time has already passed.", code="in_the_past")
        if starts_at > now + timedelta(days=MAX_DAYS_AHEAD):
            raise SlotUnavailableError("That date is too far ahead.", code="too_far_ahead")
        intervals = await self._opening_intervals(starts_at.astimezone(self.tz).date())
        if not any(opens <= starts_at and ends_at <= closes for opens, closes in intervals):
            raise SlotUnavailableError(
                "That time is outside opening hours.", code="outside_opening_hours"
            )
        if not self._has_room(
            starts_at, ends_at, await self._booked_between(starts_at, ends_at, exclude)
        ):
            raise SlotUnavailableError("That time is already booked.")
        return ends_at

    async def _opening_intervals(self, day: date) -> list[tuple[datetime, datetime]]:
        rows = await self.session.scalars(
            select(OperatingHours)
            .where(
                OperatingHours.business_id == self.business.id,
                OperatingHours.weekday == day.weekday(),
            )
            .order_by(OperatingHours.opens_at)
        )
        # UTC, so that adding durations stays correct across a clock change.
        return [
            (
                datetime.combine(day, row.opens_at, self.tz).astimezone(UTC),
                datetime.combine(day, row.closes_at, self.tz).astimezone(UTC),
            )
            for row in rows
        ]

    async def _booked_between(
        self, start: datetime, end: datetime, exclude: uuid.UUID | None
    ) -> list[tuple[datetime, datetime]]:
        query = select(Appointment.starts_at, Appointment.ends_at).where(
            Appointment.business_id == self.business.id,
            Appointment.status.in_(ACTIVE),
            Appointment.starts_at < end,
            Appointment.ends_at > start,
        )
        if exclude:
            query = query.where(Appointment.id != exclude)
        return [(row.starts_at, row.ends_at) for row in await self.session.execute(query)]

    def _has_room(
        self, start: datetime, end: datetime, booked: list[tuple[datetime, datetime]]
    ) -> bool:
        overlapping = [(s, e) for s, e in booked if s < end and e > start]
        # Occupancy only rises when an appointment starts, so those moments are all we check.
        moments = [start, *(s for s, _ in overlapping if s > start)]
        return all(
            sum(s <= moment < e for s, e in overlapping) < self.business.capacity
            for moment in moments
        )

    def _announce(self, appointment: Appointment, type_: str, title: str) -> None:
        when = appointment.starts_at.astimezone(self.tz)
        who = appointment.customer.name or appointment.customer.phone
        notify(
            self.session,
            self.business.id,
            type_,
            title,
            f"{who}: {appointment.service.name}, {when:%a %d %b at %H:%M}",
            appointment_id=appointment.id,
        )
        queue_event(
            self.session, self.business.id, "appointment.updated", {"id": str(appointment.id)}
        )
