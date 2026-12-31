"""Live updates for connected apps.

Events queue on the database session and go out only after it commits, so a client never hears
about a booking that was rolled back. Delivery is in-process: run one worker, or put Redis
pub/sub behind `EventBus` before scaling out.
"""

import asyncio
import uuid
from collections import defaultdict
from collections.abc import Callable
from contextlib import contextmanager

from sqlalchemy import event
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.orm import Session


class EventBus:
    def __init__(self) -> None:
        self._subscribers: dict[uuid.UUID, set[asyncio.Queue]] = defaultdict(set)
        # Called with every event of every business. They must not block.
        self.listeners: list[Callable[[uuid.UUID, dict], None]] = []

    @contextmanager
    def subscribe(self, business_id: uuid.UUID):
        queue: asyncio.Queue = asyncio.Queue(maxsize=200)
        self._subscribers[business_id].add(queue)
        try:
            yield queue
        finally:
            self._subscribers[business_id].discard(queue)
            if not self._subscribers[business_id]:
                del self._subscribers[business_id]

    def publish(self, business_id: uuid.UUID, message: dict) -> None:
        for queue in self._subscribers.get(business_id, ()):
            if queue.full():  # A stalled client loses its oldest events, not everyone else's.
                queue.get_nowait()
            queue.put_nowait(message)
        for listener in self.listeners:
            listener(business_id, message)


bus = EventBus()


def queue_event(session: AsyncSession, business_id: uuid.UUID, type_: str, data: dict) -> None:
    session.info.setdefault("events", []).append((business_id, {"type": type_, "data": data}))


@event.listens_for(Session, "after_commit")
def _publish(session: Session) -> None:
    for business_id, message in session.info.pop("events", []):
        bus.publish(business_id, message)


@event.listens_for(Session, "after_rollback")
def _discard(session: Session) -> None:
    session.info.pop("events", None)
