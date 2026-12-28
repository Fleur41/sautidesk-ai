"""Live updates for the web dashboard and the Android app."""

import asyncio
import contextlib

from fastapi import APIRouter, WebSocket, WebSocketDisconnect

from app.core.errors import AppError
from app.database.session import SessionFactory
from app.services.auth import authenticate
from app.services.events import bus

router = APIRouter()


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

        tasks = [asyncio.create_task(forward()), asyncio.create_task(watch_for_close())]
        await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
        for task in tasks:
            task.cancel()
            with contextlib.suppress(asyncio.CancelledError, WebSocketDisconnect, RuntimeError):
                await task
