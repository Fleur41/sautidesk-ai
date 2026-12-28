"""Firebase ID token checks against Google's public keys. No service account is needed."""

import asyncio
from functools import lru_cache

import jwt

from app.core.config import get_settings
from app.core.errors import UnauthorizedError

JWKS_URL = (
    "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"
)


@lru_cache
def _keys() -> jwt.PyJWKClient:
    return jwt.PyJWKClient(JWKS_URL, cache_keys=True, lifespan=3600)


async def verify_firebase_token(token: str) -> dict:
    project = get_settings().firebase_project_id
    try:
        # The key client does blocking I/O when its cache is cold.
        key = await asyncio.to_thread(_keys().get_signing_key_from_jwt, token)
        claims = jwt.decode(
            token,
            key.key,
            algorithms=["RS256"],
            audience=project,
            issuer=f"https://securetoken.google.com/{project}",
            options={"require": ["exp", "iat", "sub", "aud", "iss"]},
        )
    except jwt.PyJWTError as exc:
        raise UnauthorizedError("Your session is invalid or has expired.") from exc
    if not claims["sub"]:
        raise UnauthorizedError("Your session is invalid or has expired.")
    return claims
