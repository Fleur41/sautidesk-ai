import time
from collections import defaultdict, deque

from fastapi import Request

from app.core.errors import RateLimitedError


class RateLimiter:
    """Sliding window per client IP, held in memory: limits apply per process."""

    def __init__(self, limit: int, window_seconds: int):
        self.limit = limit
        self.window = window_seconds
        self.hits: dict[str, deque[float]] = defaultdict(deque)

    async def __call__(self, request: Request) -> None:
        now = time.monotonic()
        if len(self.hits) > 10_000:
            self.hits = defaultdict(
                deque, {k: v for k, v in self.hits.items() if v and v[-1] > now - self.window}
            )
        hits = self.hits[request.client.host if request.client else "unknown"]
        while hits and hits[0] <= now - self.window:
            hits.popleft()
        if len(hits) >= self.limit:
            raise RateLimitedError("Too many attempts. Please wait a moment and try again.")
        hits.append(now)


auth_limiter = RateLimiter(limit=10, window_seconds=60)
