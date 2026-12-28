from datetime import UTC, date, datetime, time, timedelta
from typing import Any
from zoneinfo import ZoneInfo

from sqlalchemy import Date, cast, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.models import AgentConfig, Appointment, Business, Call, Notification, Service
from app.repositories.base import TenantRepository
from app.services.booking import ACTIVE

ANSWERED = ("in_progress", "completed", "escalated")
MISSED = ("missed", "failed")


def add_up(days: list[dict[str, Any]]) -> dict[str, int]:
    return {
        key: sum(day[key] for day in days) for key in ("calls", "answered", "missed", "bookings")
    }


class AnalyticsService:
    def __init__(self, session: AsyncSession, business: Business):
        self.session = session
        self.business = business
        self.tz = ZoneInfo(business.timezone)

    async def daily(self, first: date, last: date) -> list[dict[str, Any]]:
        """Totals per calendar day in the business's own timezone, including empty days."""
        start = datetime.combine(first, time.min, self.tz)
        end = datetime.combine(last + timedelta(days=1), time.min, self.tz)
        call_day = cast(func.timezone(self.business.timezone, Call.started_at), Date).label("day")
        calls = await self.session.execute(
            select(
                call_day,
                func.count().label("calls"),
                func.count().filter(Call.status.in_(ANSWERED)).label("answered"),
                func.count().filter(Call.status.in_(MISSED)).label("missed"),
            )
            .where(
                Call.business_id == self.business.id,
                Call.started_at >= start,
                Call.started_at < end,
            )
            .group_by("day")
        )
        made = cast(func.timezone(self.business.timezone, Appointment.created_at), Date).label(
            "day"
        )
        bookings = await self.session.execute(
            select(made, func.count().label("bookings"))
            .where(
                Appointment.business_id == self.business.id,
                Appointment.created_at >= start,
                Appointment.created_at < end,
            )
            .group_by("day")
        )
        days = {
            first + timedelta(days=n): {"calls": 0, "answered": 0, "missed": 0, "bookings": 0}
            for n in range((last - first).days + 1)
        }
        for row in calls:
            days[row.day].update(calls=row.calls, answered=row.answered, missed=row.missed)
        for row in bookings:
            days[row.day]["bookings"] = row.bookings
        return [{"day": day, **counts} for day, counts in days.items()]

    async def dashboard(self) -> dict[str, Any]:
        now = datetime.now(UTC)
        today = now.astimezone(self.tz).date()
        yesterday, current = await self.daily(today - timedelta(days=1), today)
        week_end = datetime.combine(today + timedelta(days=7 - today.weekday()), time.min, self.tz)
        agent = await self.session.get_one(AgentConfig, self.business.id)
        calls = TenantRepository(self.session, self.business.id, Call)
        recent = await self.session.scalars(
            calls.query(Call.status != "in_progress").order_by(Call.started_at.desc()).limit(5)
        )

        def metric(key: str) -> dict[str, int]:
            return {"today": current[key], "yesterday": yesterday[key]}

        return {
            # Online means a caller would reach the agent: switched on, with a number linked.
            "agent_online": agent.enabled and self.business.twilio_number is not None,
            "agent_name": agent.agent_name,
            "total_calls": metric("calls"),
            "answered_calls": metric("answered"),
            "missed_calls": metric("missed"),
            "bookings_made": metric("bookings"),
            "upcoming_this_week": await TenantRepository(
                self.session, self.business.id, Appointment
            ).count(
                Appointment.status.in_(ACTIVE),
                Appointment.starts_at >= now,
                Appointment.starts_at < week_end,
            ),
            "unread_notifications": await TenantRepository(
                self.session, self.business.id, Notification
            ).count(Notification.read_at.is_(None)),
            "live_calls": await calls.all(
                Call.status == "in_progress", order_by=Call.started_at.desc()
            ),
            "recent_calls": list(recent),
        }

    async def overview(self, days: int) -> dict[str, Any]:
        today = datetime.now(self.tz).date()
        first = today - timedelta(days=days - 1)
        window = (
            Call.business_id == self.business.id,
            Call.started_at >= datetime.combine(first, time.min, self.tz),
        )

        async def grouped(column) -> dict[str, int]:
            rows = await self.session.execute(
                select(column, func.count()).where(*window, column.is_not(None)).group_by(column)
            )
            return {key: count for key, count in rows}

        made = (
            Appointment.business_id == self.business.id,
            Appointment.created_at >= datetime.combine(first, time.min, self.tz),
        )
        bookings = func.count().label("bookings")
        top = await self.session.execute(
            select(Service.id.label("service_id"), Service.name, bookings)
            .join(Appointment, Appointment.service_id == Service.id)
            .where(*made, Appointment.status != "cancelled")
            .group_by(Service.id)
            .order_by(bookings.desc(), Service.name)
            .limit(5)
        )
        statuses = await self.session.execute(
            select(Appointment.status, func.count()).where(*made).group_by(Appointment.status)
        )
        both = await self.daily(first - timedelta(days=days), today)
        average = await self.session.scalar(select(func.avg(Call.duration_seconds)).where(*window))
        return {
            "days": both[days:],
            "totals": add_up(both[days:]),
            "previous_totals": add_up(both[:days]),
            "top_services": [dict(row) for row in top.mappings()],
            "bookings_by_status": {status: count for status, count in statuses},
            "average_duration_seconds": round(average or 0),
            "calls_by_language": await grouped(Call.language),
            "calls_by_outcome": await grouped(Call.outcome),
        }
