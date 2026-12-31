from typing import Annotated

from fastapi import APIRouter
from pydantic import StringConstraints
from sqlalchemy import func
from sqlalchemy.dialects.postgresql import insert

from app.api.deps import CurrentUser, DbSession
from app.models import Device
from app.schemas.common import RequestModel

router = APIRouter(prefix="/devices", tags=["devices"])


class DeviceIn(RequestModel):
    installation_id: Annotated[
        str, StringConstraints(pattern=r"^[A-Za-z0-9_:-]+$", min_length=10, max_length=255)
    ]


@router.put("", status_code=204)
async def register_device(body: DeviceIn, user: CurrentUser, session: DbSession) -> None:
    """Send push notifications to this phone until the user signs out.

    A phone belongs to whoever signed in on it last."""
    await session.execute(
        insert(Device)
        .values(user_id=user.id, installation_id=body.installation_id)
        .on_conflict_do_update(
            index_elements=[Device.installation_id],
            set_={"user_id": user.id, "updated_at": func.now()},
        )
    )
    await session.commit()
