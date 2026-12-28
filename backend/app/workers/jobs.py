"""Small periodic jobs that run inside the API process."""

import asyncio
import logging
from collections.abc import Coroutine
from datetime import UTC, datetime, timedelta
from zoneinfo import ZoneInfo

from sqlalchemy import delete, or_, select, update

from app.core.config import get_settings
from app.database.session import SessionFactory
from app.models import Appointment, Business, Call, CallAction, CallMessage
from app.services.calls import finish_call
from app.services.notifications import notify

logger = logging.getLogger(__name__)

REMIND_BEFORE = timedelta(hours=1)


class BackgroundTasks:
    """Keeps running tasks referenced, which asyncio itself does not, and drains them on exit."""

    def __init__(self) -> None:
        self._tasks: set[asyncio.Task] = set()

    def spawn(self, work: Coroutine) -> None:
        task = asyncio.create_task(work)
        self._tasks.add(task)
        task.add_done_callback(self._tasks.discard)

    async def drain(self, seconds: float = 30) -> None:
        if self._tasks:
            await asyncio.wait(set(self._tasks), timeout=seconds)


async def send_reminders() -> int:
    now = datetime.now(UTC)
    async with SessionFactory() as session:
        # SKIP LOCKED: if two processes run this at once, each appointment is still reminded once.
        due = list(
            await session.scalars(
                select(Appointment)
                .where(
                    Appointment.status == "confirmed",
                    Appointment.reminded_at.is_(None),
                    Appointment.starts_at > now,
                    Appointment.starts_at <= now + REMIND_BEFORE,
                )
                .limit(200)
                .with_for_update(skip_locked=True)
            )
        )
        for appointment in due:
            appointment.reminded_at = now
            business = await session.get_one(Business, appointment.business_id)
            when = appointment.starts_at.astimezone(ZoneInfo(business.timezone))
            who = appointment.customer.name or appointment.customer.phone
            notify(
                session,
                business.id,
                "appointment_reminder",
                f"Coming up at {when:%H:%M}",
                f"{who}: {appointment.service.name}",
                appointment_id=appointment.id,
            )
        await session.commit()
        return len(due)


async def close_abandoned_calls() -> int:
    """Close calls that a crash or a lost callback left open, so they do not stay live for ever."""
    limit = timedelta(minutes=get_settings().max_call_minutes + 5)
    async with SessionFactory() as session:
        stale = await session.scalars(
            select(Call.id).where(
                Call.ended_at.is_(None), Call.started_at < datetime.now(UTC) - limit
            )
        )
        closed = [await finish_call(session, call_id, "failed") for call_id in stale.all()]
        await session.commit()
        return sum(closed)


async def erase_old_transcripts() -> None:
    """Erase what was said on old calls. The call itself stays, so the statistics stay right."""
    days = get_settings().transcript_retention_days
    if not days:
        return
    old = Call.ended_at < datetime.now(UTC) - timedelta(days=days)
    async with SessionFactory() as session:
        for model in (CallMessage, CallAction):
            await session.execute(
                delete(model).where(model.call_id.in_(select(Call.id).where(old))),
                execution_options={"synchronize_session": False},
            )
        await session.execute(
            update(Call)
            .where(old, or_(Call.summary.is_not(None), Call.escalation_reason.is_not(None)))
            .values(summary=None, escalation_reason=None),
            execution_options={"synchronize_session": False},
        )
        await session.commit()


async def run_forever() -> None:
    while True:
        for job in (send_reminders, close_abandoned_calls, erase_old_transcripts):
            try:
                await job()
            except Exception:
                logger.exception("Job %s failed", job.__name__)
        await asyncio.sleep(60)
