import uuid

from sqlalchemy.ext.asyncio import AsyncSession

from app.models import Notification
from app.services.events import queue_event


def notify(
    session: AsyncSession,
    business_id: uuid.UUID,
    type_: str,
    title: str,
    body: str = "",
    **data: object,
) -> None:
    """Record a notification. It is saved and announced when the caller commits."""
    payload = {key: str(value) for key, value in data.items()}
    session.add(
        Notification(business_id=business_id, type=type_, title=title, body=body, data=payload)
    )
    queue_event(
        session,
        business_id,
        "notification.created",
        {"type": type_, "title": title, "body": body, "data": payload},
    )
