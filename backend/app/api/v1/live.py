"""Live updates for the web dashboard and the Android app."""

import asyncio
import contextlib

from fastapi import APIRouter, WebSocket, WebSocketDisconnect

from app.core.errors import AppError
from app.database.session import SessionFactory
from app.models import User
from app.services.auth import authenticate
from app.services.events import bus

router = APIRouter()

CHECK_SESSION_SECONDS = 60


@router.websocket("/live")
async def live(ws: WebSocket) -> None:
    """The client's first message is {"token": "<access token>"}.

    A token in the URL would end up in proxy and server logs.
    """
    await ws.accept()
    try:
        first = await asyncio.wait_for(ws.receive_json(), timeout=10)
        async with SessionFactory() as session:
            user = await authenticate(session, str(first["token"]))
    except (AppError, TimeoutError, ValueError, KeyError, TypeError):
        await ws.close(code=4401, reason="unauthorized")
        return
    except WebSocketDisconnect:
        return

    with bus.subscribe(user.business_id) as queue:
        await ws.send_json({"type": "ready", "data": {}})

        async def forward() -> None:
            while True:
                try:
                    message = await asyncio.wait_for(queue.get(), timeout=25)
                except TimeoutError:
                    message = {"type": "ping", "data": {}}
                await ws.send_json(message)

        async def watch_for_close() -> None:
            while True:
                await ws.receive_text()

        async def watch_for_sign_out() -> None:
            """Signing out or changing the password must also end what is already open."""
            while True:
                await asyncio.sleep(CHECK_SESSION_SECONDS)
                async with SessionFactory() as session:
                    current = await session.get(User, user.id)
                if current is None or current.token_version != user.token_version:
                    return

        signed_out = asyncio.create_task(watch_for_sign_out())
        tasks = [
            asyncio.create_task(forward()),
            asyncio.create_task(watch_for_close()),
            signed_out,
        ]
        await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
        if signed_out.done() and not signed_out.exception():
            with contextlib.suppress(RuntimeError):
                await ws.close(code=4401, reason="unauthorized")
        for task in tasks:
            task.cancel()
            with contextlib.suppress(asyncio.CancelledError, WebSocketDisconnect, RuntimeError):
                await task
