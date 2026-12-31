"""Sends messages to phones through Firebase Cloud Messaging."""

import asyncio
import time

import httpx
import jwt

from app.core.config import get_settings

TOKEN_URL = "https://oauth2.googleapis.com/token"
SCOPE = "https://www.googleapis.com/auth/firebase.messaging"
RETRY_AFTER_SECONDS = (1, 4)

_access: tuple[str, float] = ("", 0)  # The token, and when to stop using it.


async def _access_token(client: httpx.AsyncClient, account: dict) -> str:
    global _access
    token, until = _access
    now = time.time()
    if now < until:
        return token
    claims = {
        "iss": account["client_email"],
        "scope": SCOPE,
        "aud": TOKEN_URL,
        "iat": int(now),
        "exp": int(now) + 3600,
    }
    response = await client.post(
        TOKEN_URL,
        data={
            "grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
            "assertion": jwt.encode(claims, account["private_key"], algorithm="RS256"),
        },
    )
    response.raise_for_status()
    answer = response.json()
    _access = (answer["access_token"], now + answer["expires_in"] - 60)
    return _access[0]


def _is_gone(response: httpx.Response) -> bool:
    """Whether the app was removed from the phone, or signed out of notifications."""
    if response.status_code != 404:
        return False
    try:
        details = response.json()["error"].get("details", [])
    except (ValueError, KeyError):
        return False
    return any(detail.get("errorCode") == "UNREGISTERED" for detail in details)


async def send_push(installation_id: str, data: dict[str, str], keep_seconds: int) -> bool:
    """Send [data] to one phone. False means that the phone is gone and should be forgotten.

    The app builds the notification itself, so it can drop one that arrives after signing out."""
    account = get_settings().service_account
    if account is None:
        raise RuntimeError("Push notifications are not configured.")
    message = {
        "fid": installation_id,
        "data": data,
        "android": {"priority": "HIGH", "ttl": f"{keep_seconds}s"},
    }
    url = f"https://fcm.googleapis.com/v1/projects/{account['project_id']}/messages:send"
    async with httpx.AsyncClient(timeout=15) as client:
        for pause in (*RETRY_AFTER_SECONDS, None):
            try:
                token = await _access_token(client, account)
                response = await client.post(
                    url, headers={"Authorization": f"Bearer {token}"}, json={"message": message}
                )
                if _is_gone(response):
                    return False
                response.raise_for_status()
                return True
            except httpx.HTTPError as exc:
                status = exc.response.status_code if isinstance(exc, httpx.HTTPStatusError) else 503
                if pause is None or status < 500:
                    raise
            await asyncio.sleep(pause)
    return True
