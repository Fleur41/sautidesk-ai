from sqlalchemy.ext.asyncio import AsyncSession

from app.models import Business, Notification
from app.services.events import queue_event

MUTED_BY = {
    "missed_call": "notify_calls",
    "appointment_created": "notify_bookings",
    "appointment_changed": "notify_bookings",
    "appointment_cancelled": "notify_bookings",
    "appointment_reminder": "notify_bookings",
}


def notify(
    session: AsyncSession,
    business: Business,
    type_: str,
    title: str,
    body: str = "",
    **data: object,
) -> None:
    """Record a notification, unless the business has turned that kind off.

    It is saved and announced when the caller commits."""
    if type_ in MUTED_BY and not getattr(business, MUTED_BY[type_]):
        return
    payload = {key: str(value) for key, value in data.items()}
    session.add(
        Notification(business_id=business.id, type=type_, title=title, body=body, data=payload)
    )
    queue_event(
        session,
        business.id,
        "notification.created",
        {"type": type_, "title": title, "body": body, "data": payload},
    )
