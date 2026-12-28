import time
from collections import defaultdict, deque

from fastapi import Request

from app.core.config import get_settings
from app.core.errors import RateLimitedError


def client_address(request: Request) -> str:
    header = get_settings().client_ip_header
    if header and (address := request.headers.get(header)):
        return address
    return request.client.host if request.client else "unknown"


class RateLimiter:
    """Sliding window per key, held in memory: limits apply per process.

    As a FastAPI dependency, the key is the visitor's address.
    """

    def __init__(self, limit: int, window_seconds: int):
        self.limit = limit
        self.window = window_seconds
        self.hits: dict[str, deque[float]] = defaultdict(deque)

    async def __call__(self, request: Request) -> None:
        if not self.allow(client_address(request)):
            raise RateLimitedError("Too many attempts. Please wait a moment and try again.")

    def allow(self, key: str) -> bool:
        now = time.monotonic()
        if len(self.hits) > 10_000:
            self.hits = defaultdict(
                deque, {k: v for k, v in self.hits.items() if v and v[-1] > now - self.window}
            )
        hits = self.hits[key]
        while hits and hits[0] <= now - self.window:
            hits.popleft()
        if len(hits) >= self.limit:
            return False
        hits.append(now)
        return True


auth_limiter = RateLimiter(limit=10, window_seconds=60)
# Per email address, so that nobody can flood a mailbox.
reset_email_limiter = RateLimiter(limit=3, window_seconds=15 * 60)
