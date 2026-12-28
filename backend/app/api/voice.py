"""Twilio's side of the platform: the incoming call, the live relay and the end of the call."""

import asyncio
import logging
import uuid
from contextlib import suppress
from datetime import datetime, timedelta
from typing import Annotated
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Depends, Response, WebSocket, WebSocketDisconnect
from sqlalchemy import select

from app.agents.prompt import build_system
from app.agents.session import LIVE_SESSIONS, CallSession, summarize_call
from app.agents.tools import ToolContext
from app.api.deps import DbSession
from app.core.config import get_settings
from app.core.errors import UnauthorizedError
from app.core.phone import mask_phone
from app.core.security import create_token, decode_token
from app.database.session import SessionFactory
from app.integrations.twilio import (
    parse_handoff,
    relay_signature_ok,
    relay_twiml,
    say_twiml,
    verified_form,
)
from app.models import AgentConfig, Business, Call, Customer, Faq, OperatingHours, Service
from app.repositories.base import TenantRepository
from app.services.calls import finish_call, start_call

logger = logging.getLogger(__name__)
router = APIRouter(prefix="/voice", tags=["twilio"], include_in_schema=False)

TwilioForm = Annotated[dict[str, str], Depends(verified_form)]


def languages_for(agent: AgentConfig) -> tuple[str, ...]:
    """The server can switch Kiswahili off for everyone, and each business for itself."""
    return ("en", "sw") if get_settings().kiswahili_enabled and agent.kiswahili_enabled else ("en",)


def twiml(body: str) -> Response:
    return Response(body, media_type="application/xml")


@router.post("/incoming")
async def incoming(form: TwilioForm, session: DbSession) -> Response:
    """A call came in. Work out which business was dialled and connect the agent."""
    business = await session.scalar(
        select(Business).where(Business.twilio_number == form.get("To", ""))
    )
    if business is None:
        logger.warning("Call to a number with no business: %s", mask_phone(form.get("To")))
        return twiml(say_twiml("Sorry, this number is not in service."))
    agent = await session.get_one(AgentConfig, business.id)
    languages = languages_for(agent)
    language = agent.default_language if agent.default_language in languages else "en"
    call = await start_call(
        session,
        business,
        sid=form["CallSid"],
        from_number=form.get("From", "unknown")[:64],
        language=language,
    )
    if not agent.enabled:
        dial = agent.escalation_phone
        await finish_call(session, call.id, "completed" if dial else "missed")
        await session.commit()
        message = "" if dial else "Sorry, nobody can take your call right now. Please try later."
        return twiml(say_twiml(message, dial=dial))

    services = await TenantRepository(session, business.id, Service).all(Service.active)
    await session.commit()
    # Ties the relay connection to this call. Twilio echoes it back in the setup message.
    token = create_token("relay", call.id, timedelta(minutes=5))
    hints = [business.name, agent.agent_name, "Kiswahili", "Swahili", *(s.name for s in services)]
    return twiml(
        relay_twiml(
            token=token, language=language, languages=languages, voice=agent.voice, hints=hints
        )
    )


async def open_session(ws: WebSocket, call_id: uuid.UUID) -> CallSession | None:
    async with SessionFactory() as db:
        call = await db.get(Call, call_id)
        if call is None or call.ended_at is not None:
            return None
        business = await db.get_one(Business, call.business_id)
        agent = await db.get_one(AgentConfig, business.id)
        customer = await db.get(Customer, call.customer_id) if call.customer_id else None
        system = build_system(
            business=business,
            agent=agent,
            hours=await TenantRepository(db, business.id, OperatingHours).all(
                order_by=OperatingHours.opens_at
            ),
            services=await TenantRepository(db, business.id, Service).all(
                Service.active, order_by=Service.name
            ),
            faqs=await TenantRepository(db, business.id, Faq).all(order_by=Faq.created_at),
            customer=customer,
            language=call.language,
            now=datetime.now(ZoneInfo(business.timezone)),
        )
    return CallSession(
        ctx=ToolContext(
            sessions=SessionFactory,
            business_id=business.id,
            call_id=call.id,
            customer_id=call.customer_id,
            language=call.language,
            languages=languages_for(agent),
        ),
        llm=ws.app.state.llm,
        send=ws.send_json,
        system=system,
        business_name=business.name,
        agent_name=agent.agent_name,
        greetings={"en": agent.greeting, "sw": agent.greeting_sw},
    )


@router.websocket("/relay")
async def relay(ws: WebSocket) -> None:
    if not relay_signature_ok(ws):
        logger.warning("Refused a relay connection with a bad signature")
        await ws.close(code=1008)
        return
    await ws.accept()
    try:
        setup = await asyncio.wait_for(ws.receive_json(), timeout=10)
        claims = decode_token(setup["customParameters"]["token"], "relay")
        call_id = uuid.UUID(claims["sub"])
    except (KeyError, TypeError, ValueError, TimeoutError, UnauthorizedError):
        await ws.close(code=1008)
        return
    except WebSocketDisconnect:
        return
    session = await open_session(ws, call_id)
    if session is None:
        await ws.close(code=1008)
        return

    async def listen() -> None:
        while True:
            await session.handle(await ws.receive_json())

    status = "completed"
    listener: asyncio.Task | None = None
    ended = asyncio.create_task(session.ended.wait())
    LIVE_SESSIONS[call_id] = session
    try:
        await session.greet()
        listener = asyncio.create_task(listen())
        done, _ = await asyncio.wait(
            {listener, ended},
            timeout=get_settings().max_call_minutes * 60,
            return_when=asyncio.FIRST_COMPLETED,
        )
        if not done:
            await session.say_goodbye("time_limit")
        elif listener in done:
            listener.result()  # Raises whatever stopped it, normally the disconnect.
    except WebSocketDisconnect:
        pass  # The caller hung up.
    except Exception:
        logger.exception("Relay failed on call %s", call_id)
        status = "failed"
    finally:
        LIVE_SESSIONS.pop(call_id, None)
        for task in (listener, ended):
            if task:
                task.cancel()
                with suppress(asyncio.CancelledError, WebSocketDisconnect, Exception):
                    await task
        await session.close()
        async with SessionFactory() as db:
            await finish_call(db, call_id, status)
            await db.commit()
        ws.app.state.background.spawn(summarize_call(SessionFactory, session.llm, call_id))
        with suppress(RuntimeError, WebSocketDisconnect):
            await ws.close()


async def call_for(session, form: dict[str, str]) -> Call | None:
    return await session.scalar(select(Call).where(Call.twilio_call_sid == form.get("CallSid", "")))


@router.post("/session-ended")
async def session_ended(form: TwilioForm, session: DbSession) -> Response:
    """The relay finished. Transfer the caller if the agent asked to, otherwise hang up."""
    call = await call_for(session, form)
    if call is None:
        return twiml(say_twiml())
    failed = form.get("SessionStatus") == "failed"
    if failed:
        logger.error("Relay session failed: %s %s", form.get("ErrorCode"), form.get("ErrorMessage"))
    await finish_call(session, call.id, "failed" if failed else "completed")
    await session.commit()
    if not failed and parse_handoff(form.get("HandoffData")).get("reason") != "escalate":
        return twiml(say_twiml())
    # The number comes from our settings, never from the request.
    agent = await session.get_one(AgentConfig, call.business_id)
    if agent.escalation_phone:
        return twiml(
            say_twiml("Please hold while I connect you to the team.", dial=agent.escalation_phone)
        )
    return twiml(say_twiml("Sorry, something went wrong. Please call again." if failed else ""))


@router.post("/status")
async def call_status(form: TwilioForm, session: DbSession) -> Response:
    """Twilio's own end-of-call notice. It closes calls whose relay never connected."""
    ended = {"completed", "busy", "failed", "no-answer", "canceled"}
    if form.get("CallStatus") in ended and (call := await call_for(session, form)):
        await finish_call(session, call.id, "missed")
        await session.commit()
    return Response(status_code=204)
