import uuid
from datetime import UTC, datetime
from typing import Annotated

from fastapi import APIRouter, Query
from sqlalchemy import delete, or_, update
from sqlalchemy.orm import selectinload

from app.agents.session import LIVE_SESSIONS
from app.api.deps import CurrentBusiness, DbSession, OwnerOnly, Paging
from app.core.errors import ConflictError
from app.integrations.twilio import hang_up
from app.models import Call, Customer, Notification
from app.repositories.base import TenantRepository
from app.schemas.call import (
    AnalyticsOut,
    CallDetail,
    CallOut,
    CallStatus,
    DashboardOut,
    NotificationOut,
    SayRequest,
    UnreadCount,
)
from app.schemas.common import AwareTime, Language, Page
from app.services.analytics import AnalyticsService
from app.services.events import queue_event

router = APIRouter()


@router.get("/dashboard", response_model=DashboardOut, tags=["dashboard"])
async def dashboard(business: CurrentBusiness, session: DbSession):
    return await AnalyticsService(session, business).dashboard()


@router.get("/analytics", response_model=AnalyticsOut, tags=["analytics"])
async def analytics(
    business: CurrentBusiness, session: DbSession, days: Annotated[int, Query(ge=1, le=90)] = 30
):
    return await AnalyticsService(session, business).overview(days)


@router.get("/calls", response_model=Page[CallOut], tags=["calls"])
async def list_calls(
    business: CurrentBusiness,
    session: DbSession,
    paging: Paging,
    q: Annotated[str | None, Query(max_length=100, description="Number, name or summary")] = None,
    status: Annotated[list[CallStatus] | None, Query()] = None,
    language: Language | None = None,
    customer_id: uuid.UUID | None = None,
    started_from: AwareTime | None = None,
    started_before: AwareTime | None = None,
):
    where = []
    if q and q.strip():
        term = q.strip()
        where.append(
            or_(
                Call.from_number.icontains(term, autoescape=True),
                Call.summary.icontains(term, autoescape=True),
                Call.customer.has(Customer.name.icontains(term, autoescape=True)),
            )
        )
    if status:
        where.append(Call.status.in_(status))
    if language:
        where.append(Call.language == language)
    if customer_id:
        where.append(Call.customer_id == customer_id)
    if started_from:
        where.append(Call.started_at >= started_from)
    if started_before:
        where.append(Call.started_at < started_before)
    return await TenantRepository(session, business.id, Call).page(
        paging, *where, order_by=Call.started_at.desc()
    )


@router.get("/calls/{call_id}", response_model=CallDetail, tags=["calls"])
async def read_call(call_id: uuid.UUID, business: CurrentBusiness, session: DbSession):
    """The call with its transcript and the actions the agent took."""
    return await TenantRepository(session, business.id, Call).get(
        call_id, selectinload(Call.messages), selectinload(Call.actions)
    )


@router.delete("/calls/{call_id}", status_code=204, tags=["calls"], dependencies=[OwnerOnly])
async def delete_call(call_id: uuid.UUID, business: CurrentBusiness, session: DbSession):
    """Delete a finished call with its transcript. Bookings made during it are kept."""
    call = await TenantRepository(session, business.id, Call).get(call_id)
    if call.ended_at is None:
        raise ConflictError("End the call before deleting it.")
    await session.execute(delete(Call).where(Call.id == call.id))  # The database cascades.
    queue_event(session, business.id, "call.deleted", {"id": str(call_id)})
    await session.commit()


@router.post("/calls/{call_id}/end", status_code=202, tags=["calls"])
async def end_call(call_id: uuid.UUID, business: CurrentBusiness, session: DbSession):
    """Hang up a live call. The record closes when Twilio confirms."""
    call = await TenantRepository(session, business.id, Call).get(call_id)
    if call.ended_at is not None:
        raise ConflictError("This call has already ended.")
    await hang_up(call.twilio_call_sid)


@router.post("/calls/{call_id}/say", status_code=204, tags=["calls"])
async def say_on_call(
    call_id: uuid.UUID, body: SayRequest, business: CurrentBusiness, session: DbSession
):
    """Speak a typed line to the caller. The agent stops, hears about it, and carries on after."""
    call = await TenantRepository(session, business.id, Call).get(call_id)
    live = LIVE_SESSIONS.get(call.id)
    if live is None or not await live.staff_says(body.text):
        raise ConflictError("This call is not connected any more.")


@router.get("/notifications", response_model=Page[NotificationOut], tags=["notifications"])
async def list_notifications(
    business: CurrentBusiness, session: DbSession, paging: Paging, unread_only: bool = False
):
    where = [Notification.read_at.is_(None)] if unread_only else []
    return await TenantRepository(session, business.id, Notification).page(
        paging, *where, order_by=Notification.created_at.desc()
    )


@router.get("/notifications/unread-count", response_model=UnreadCount, tags=["notifications"])
async def unread_count(business: CurrentBusiness, session: DbSession):
    repo = TenantRepository(session, business.id, Notification)
    return {"unread": await repo.count(Notification.read_at.is_(None))}


@router.post("/notifications/read-all", status_code=204, tags=["notifications"])
async def mark_all_read(business: CurrentBusiness, session: DbSession):
    await session.execute(
        update(Notification)
        .where(Notification.business_id == business.id, Notification.read_at.is_(None))
        .values(read_at=datetime.now(UTC))
    )
    await session.commit()


@router.post("/notifications/{notification_id}/read", status_code=204, tags=["notifications"])
async def mark_read(notification_id: uuid.UUID, business: CurrentBusiness, session: DbSession):
    notification = await TenantRepository(session, business.id, Notification).get(notification_id)
    notification.read_at = notification.read_at or datetime.now(UTC)
    await session.commit()
