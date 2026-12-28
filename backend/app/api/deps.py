from typing import Annotated

from fastapi import Depends
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import ForbiddenError, UnauthorizedError
from app.database.session import get_session
from app.models import Business, User
from app.schemas.common import PageParams
from app.services.auth import authenticate

bearer = HTTPBearer(auto_error=False)

DbSession = Annotated[AsyncSession, Depends(get_session)]
Credentials = Annotated[HTTPAuthorizationCredentials | None, Depends(bearer)]
Paging = Annotated[PageParams, Depends()]


async def get_current_user(session: DbSession, credentials: Credentials) -> User:
    if credentials is None:
        raise UnauthorizedError("Sign in to continue.")
    return await authenticate(session, credentials.credentials)


CurrentUser = Annotated[User, Depends(get_current_user)]


async def get_business(session: DbSession, user: CurrentUser) -> Business:
    """The tenant for this request. It comes from the user, never from client input."""
    return await session.get_one(Business, user.business_id)


CurrentBusiness = Annotated[Business, Depends(get_business)]


async def require_owner(user: CurrentUser) -> None:
    if user.role != "owner":
        raise ForbiddenError("Only the business owner can change this.")


OwnerOnly = Depends(require_owner)
