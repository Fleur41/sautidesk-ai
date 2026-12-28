import uuid
from datetime import time, timedelta

import jwt
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.config import get_settings
from app.core.errors import ConflictError, ForbiddenError, UnauthorizedError
from app.core.security import create_token, decode_token, hash_password, verify_password
from app.integrations.firebase import verify_firebase_token
from app.models import AgentConfig, Business, OperatingHours, User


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
