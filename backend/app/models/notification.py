from datetime import datetime

from sqlalchemy import DateTime, String, Text
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.database.session import Base
from app.models.base import IdMixin, TenantMixin, TimestampMixin


class Notification(IdMixin, TenantMixin, TimestampMixin, Base):
    __tablename__ = "notifications"

    # missed_call | appointment_created | appointment_changed | appointment_cancelled
    # | appointment_reminder | escalation
    type: Mapped[str] = mapped_column(String(30))
    title: Mapped[str] = mapped_column(String(160))
    body: Mapped[str] = mapped_column(Text, default="")
    data: Mapped[dict] = mapped_column(JSONB, default=dict)  # Ids for deep links.
    read_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
