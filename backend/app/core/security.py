import uuid
from datetime import UTC, datetime, timedelta

import jwt
from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerificationError

from app.core.config import get_settings
from app.core.errors import UnauthorizedError

_hasher = PasswordHasher()
# Verified when the email is unknown, so both cases take the same time.
_DUMMY_HASH = _hasher.hash("no-such-user")


def hash_password(password: str) -> str:
    return _hasher.hash(password)


def verify_password(password: str, password_hash: str | None) -> bool:
    try:
        return _hasher.verify(password_hash or _DUMMY_HASH, password) and password_hash is not None
    except (VerificationError, InvalidHashError):
        return False


def create_token(kind: str, subject: uuid.UUID, lifetime: timedelta, **claims: object) -> str:
    now = datetime.now(UTC)
    payload = {
        "iss": "sautidesk",
        "typ": kind,
        "sub": str(subject),
        "iat": now,
        "exp": now + lifetime,
        **claims,
    }
    return jwt.encode(payload, get_settings().jwt_secret.get_secret_value(), algorithm="HS256")


def decode_token(token: str, kind: str) -> dict:
    try:
        payload = jwt.decode(
            token,
            get_settings().jwt_secret.get_secret_value(),
            algorithms=["HS256"],
            issuer="sautidesk",
            options={"require": ["exp", "sub", "typ"]},
        )
    except jwt.PyJWTError as exc:
        raise UnauthorizedError("Your session is invalid or has expired.") from exc
    if payload["typ"] != kind:
        raise UnauthorizedError("Your session is invalid or has expired.")
    return payload
