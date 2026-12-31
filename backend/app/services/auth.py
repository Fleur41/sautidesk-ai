import logging
import uuid
from datetime import time, timedelta

import httpx
import jwt
from sqlalchemy import delete, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import get_settings
from app.core.errors import AppError, ConflictError, ForbiddenError, UnauthorizedError
from app.core.ratelimit import reset_email_limiter
from app.core.security import create_token, decode_token, hash_password, verify_password
from app.database.session import SessionFactory
from app.integrations.email import send_email
from app.integrations.firebase import verify_firebase_token
from app.models import AgentConfig, Business, Device, OperatingHours, User

logger = logging.getLogger(__name__)

RESET_MINUTES = 30


async def create_account(
    session: AsyncSession,
    *,
    email: str,
    full_name: str,
    business_name: str,
    password: str | None = None,
    firebase_uid: str | None = None,
) -> User:
    """Create a business with its owner. Hours start as Monday to Saturday, 8:00 to 18:00."""
    business = Business(name=business_name)
    session.add(business)
    await session.flush()
    user = User(
        business_id=business.id,
        email=email.lower(),
        full_name=full_name,
        role="owner",
        password_hash=hash_password(password) if password else None,
        firebase_uid=firebase_uid,
    )
    session.add_all(
        [
            user,
            AgentConfig(business_id=business.id),
            *(
                OperatingHours(
                    business_id=business.id, weekday=day, opens_at=time(8), closes_at=time(18)
                )
                for day in range(6)
            ),
        ]
    )
    try:
        await session.commit()
    except IntegrityError as exc:
        await session.rollback()
        raise ConflictError("An account with this email already exists.") from exc
    return user


async def login(session: AsyncSession, email: str, password: str) -> User:
    user = await session.scalar(select(User).where(User.email == email))
    if not verify_password(password, user.password_hash if user else None) or user is None:
        raise UnauthorizedError("Incorrect email or password.", code="invalid_credentials")
    return user


def issue_tokens(user: User) -> dict:
    settings = get_settings()
    lifetime = timedelta(minutes=settings.access_token_minutes)
    return {
        "access_token": create_token("access", user.id, lifetime, ver=user.token_version),
        "refresh_token": create_token(
            "refresh", user.id, timedelta(days=settings.refresh_token_days), ver=user.token_version
        ),
        "expires_in": int(lifetime.total_seconds()),
        "user": user,
    }


async def user_from_local_token(session: AsyncSession, token: str, kind: str = "access") -> User:
    claims = decode_token(token, kind)
    user = await session.get(User, uuid.UUID(claims["sub"]))
    if user is None or user.token_version != claims.get("ver"):
        raise UnauthorizedError("Your session is invalid or has expired.")
    return user


async def sign_out_everywhere(session: AsyncSession, user: User) -> None:
    """End every session and reset link, and stop push notifications. The caller commits."""
    user.token_version += 1
    await session.execute(delete(Device).where(Device.user_id == user.id))


def reset_link(user: User) -> str:
    """A link that works once: using it changes the token version, which the link contains."""
    token = create_token("reset", user.id, timedelta(minutes=RESET_MINUTES), ver=user.token_version)
    # Browsers do not send what follows "#", so the token stays out of server logs.
    return f"{get_settings().dashboard_url}/reset-password#{token}"


async def email_reset_link(email: str) -> None:
    """Runs after the reply was sent, so its timing does not tell whether the account exists."""
    async with SessionFactory() as session:
        user = await session.scalar(select(User).where(User.email == email))
    # Accounts without a password sign in with Firebase, which has its own reset.
    if user is None or user.password_hash is None or not reset_email_limiter.allow(email):
        return
    try:
        await send_email(
            email,
            "Choose a new SautiDesk AI password",
            f"Hello {user.full_name},\n\n"
            "Open this link to choose a new password. "
            f"It works once, for {RESET_MINUTES} minutes:\n\n"
            f"{reset_link(user)}\n\n"
            "If you did not ask for this, ignore this email. Your password stays the same.\n",
        )
    except httpx.HTTPStatusError as exc:  # Neither the address nor the link belongs in the log.
        logger.error("Brevo refused a password email: HTTP %s", exc.response.status_code)
    except httpx.HTTPError as exc:
        logger.error("Could not send a password email: %s", type(exc).__name__)


async def reset_password(session: AsyncSession, token: str, password: str) -> None:
    try:
        user = await user_from_local_token(session, token, "reset")
    except UnauthorizedError as exc:
        raise AppError(
            "This link has expired or was already used. Ask for a new one.", code="invalid_link"
        ) from exc
    user.password_hash = hash_password(password)
    await sign_out_everywhere(session, user)
    await session.commit()


def _is_firebase(token: str) -> bool:
    """Choose which verifier to run. The verifier, not this check, decides whether to trust it."""
    try:
        return jwt.get_unverified_header(token).get("alg") == "RS256"
    except jwt.PyJWTError:
        return False


async def authenticate(session: AsyncSession, token: str) -> User:
    settings = get_settings()
    if settings.firebase_project_id and _is_firebase(token):
        claims = await verify_firebase_token(token)
        user = await session.scalar(select(User).where(User.firebase_uid == claims["sub"]))
        if user is None:
            raise ForbiddenError(
                "Finish setting up your business to continue.", code="registration_required"
            )
        return user
    if not settings.local_auth_enabled:
        raise UnauthorizedError("Your session is invalid or has expired.")
    return await user_from_local_token(session, token)
