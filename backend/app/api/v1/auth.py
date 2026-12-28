from fastapi import APIRouter, Depends

from app.api.deps import Credentials, CurrentUser, DbSession
from app.core.config import get_settings
from app.core.errors import AppError, ForbiddenError, NotFoundError, UnauthorizedError
from app.core.ratelimit import auth_limiter
from app.integrations.firebase import verify_firebase_token
from app.schemas.auth import (
    FirebaseRegisterRequest,
    LoginRequest,
    RefreshRequest,
    RegisterRequest,
    TokenResponse,
    UserOut,
    UserUpdate,
)
from app.services import auth as service

router = APIRouter(prefix="/auth", tags=["auth"])
limited = [Depends(auth_limiter)]


def require_local_auth() -> None:
    if not get_settings().local_auth_enabled:
        raise ForbiddenError("Sign in with Firebase.", code="local_auth_disabled")


local = [*limited, Depends(require_local_auth)]


@router.post("/register", response_model=TokenResponse, status_code=201, dependencies=local)
async def register(body: RegisterRequest, session: DbSession):
    user = await service.create_account(session, **body.model_dump())
    return service.issue_tokens(user)


@router.post("/login", response_model=TokenResponse, dependencies=local)
async def login(body: LoginRequest, session: DbSession):
    return service.issue_tokens(await service.login(session, body.email, body.password))


@router.post("/refresh", response_model=TokenResponse, dependencies=local)
async def refresh(body: RefreshRequest, session: DbSession):
    user = await service.user_from_local_token(session, body.refresh_token, "refresh")
    return service.issue_tokens(user)


@router.post("/firebase/register", response_model=UserOut, status_code=201, dependencies=limited)
async def register_with_firebase(
    body: FirebaseRegisterRequest, session: DbSession, credentials: Credentials
):
    """Create the business after a first Firebase sign-in. Send the ID token as the bearer token."""
    if not get_settings().firebase_project_id:
        raise NotFoundError("Firebase sign-in is not configured.")
    if credentials is None:
        raise UnauthorizedError("Sign in to continue.")
    claims = await verify_firebase_token(credentials.credentials)
    if not claims.get("email"):
        raise AppError("Your Firebase account needs an email address.", code="email_required")
    return await service.create_account(
        session, email=claims["email"], firebase_uid=claims["sub"], **body.model_dump()
    )


@router.post("/logout", status_code=204)
async def logout(user: CurrentUser, session: DbSession):
    """Sign out everywhere. Firebase clients also call signOut() in the Firebase SDK."""
    user.token_version += 1
    await session.commit()


@router.get("/me", response_model=UserOut)
async def me(user: CurrentUser):
    return user


@router.patch("/me", response_model=UserOut)
async def update_me(body: UserUpdate, user: CurrentUser, session: DbSession):
    for field, value in body.model_dump(exclude_none=True).items():
        setattr(user, field, value)
    await session.commit()
    return user
