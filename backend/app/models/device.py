import uuid

from sqlalchemy import ForeignKey, String
from sqlalchemy.orm import Mapped, mapped_column

from app.database.session import Base
from app.models.base import IdMixin, TimestampMixin


class Device(IdMixin, TimestampMixin, Base):
    """A phone that gets push notifications for the person signed in on it."""

    __tablename__ = "devices"

    user_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), index=True
    )
    installation_id: Mapped[str] = mapped_column(String(255), unique=True)  # From Firebase.
