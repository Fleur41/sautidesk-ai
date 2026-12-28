import uuid
from datetime import date, datetime
from typing import Any, Literal

from app.schemas.common import ApiModel, Language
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
    role: Literal["caller", "agent"]
    text: str
    interrupted: bool
    created_at: datetime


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


class AnalyticsOut(ApiModel):
    days: list[DailyStats]
    average_duration_seconds: int
    calls_by_language: dict[str, int]
    calls_by_outcome: dict[str, int]
