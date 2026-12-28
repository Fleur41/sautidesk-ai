import uuid
from datetime import date, datetime
from typing import Annotated, Any, Literal

from pydantic import StringConstraints

from app.schemas.common import ApiModel, Language, RequestModel
from app.schemas.customer import CustomerOut

CallStatus = Literal["in_progress", "completed", "escalated", "missed", "failed"]


class CallOut(ApiModel):
    id: uuid.UUID
    from_number: str
    status: CallStatus
    language: Language
    started_at: datetime
    ended_at: datetime | None
    duration_seconds: int | None
    summary: str | None
    outcome: str | None
    escalation_reason: str | None
    customer: CustomerOut | None


class CallMessageOut(ApiModel):
    id: int
    role: Literal["caller", "agent", "staff"]
    text: str
    interrupted: bool
    created_at: datetime


class SayRequest(RequestModel):
    text: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=300)]


class CallActionOut(ApiModel):
    id: int
    tool: str
    arguments: dict[str, Any]
    result: dict[str, Any]
    succeeded: bool
    created_at: datetime


class CallDetail(CallOut):
    messages: list[CallMessageOut]
    actions: list[CallActionOut]


class NotificationOut(ApiModel):
    id: uuid.UUID
    type: str
    title: str
    body: str
    data: dict[str, Any]
    read_at: datetime | None
    created_at: datetime


class UnreadCount(ApiModel):
    unread: int


class Metric(ApiModel):
    today: int
    yesterday: int


class DashboardOut(ApiModel):
    agent_online: bool
    agent_name: str
    total_calls: Metric
    answered_calls: Metric
    missed_calls: Metric
    bookings_made: Metric
    upcoming_this_week: int
    unread_notifications: int
    live_calls: list[CallOut]
    recent_calls: list[CallOut]


class DailyStats(ApiModel):
    day: date
    calls: int
    answered: int
    missed: int
    bookings: int


class Totals(ApiModel):
    calls: int
    answered: int
    missed: int
    bookings: int


class ServiceBookings(ApiModel):
    service_id: uuid.UUID
    name: str
    bookings: int


class AnalyticsOut(ApiModel):
    days: list[DailyStats]
    totals: Totals
    previous_totals: Totals  # The same number of days just before, to show the change.
    top_services: list[ServiceBookings]  # Cancelled bookings are not counted.
    bookings_by_status: dict[str, int]
    average_duration_seconds: int
    calls_by_language: dict[str, int]
    calls_by_outcome: dict[str, int]
