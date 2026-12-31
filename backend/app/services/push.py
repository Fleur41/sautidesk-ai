"""Passes saved notifications on to the team's phones."""

import asyncio
import logging
import uuid

import httpx
from sqlalchemy import delete, select

from app.database.session import SessionFactory
from app.integrations.push import send_push
from app.models import Device, User

logger = logging.getLogger(__name__)

HOUR = 3600


async def push_to_team(business_id: uuid.UUID, notification: dict) -> None:
    """[notification] is the data of a "notification.created" event."""
    async with SessionFactory() as session:
        found = await session.scalars(
            select(Device.installation_id).join(User).where(User.business_id == business_id)
        )
        phones = found.all()
    if not phones:
        return
    kind = notification["type"]
    data = {
        **notification["data"],
        "type": kind,
        "title": notification["title"],
        "body": notification["body"][:500],  # Google refuses messages over 4 KB.
    }
    # A phone that was off should not be reminded of an appointment that has begun.
    keep = HOUR if kind == "appointment_reminder" else 24 * HOUR
    results = await asyncio.gather(
        *(send_push(phone, data, keep) for phone in phones), return_exceptions=True
    )
    for result in results:  # Neither the phone nor the message belongs in the log.
        if isinstance(result, httpx.HTTPStatusError):
            logger.error("Google refused a push notification: HTTP %s", result.response.status_code)
        elif isinstance(result, BaseException):
            logger.error("Could not send a push notification: %s", type(result).__name__)
    if gone := [phone for phone, result in zip(phones, results, strict=True) if result is False]:
        async with SessionFactory() as session:
            await session.execute(delete(Device).where(Device.installation_id.in_(gone)))
            await session.commit()
