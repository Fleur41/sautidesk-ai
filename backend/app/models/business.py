import uuid
from datetime import time
from decimal import Decimal

from sqlalchemy import CheckConstraint, ForeignKey, Numeric, String, Text, Time, true
from sqlalchemy.orm import Mapped, mapped_column

from app.database.session import Base
from app.models.base import IdMixin, TenantMixin, TimestampMixin


class Business(IdMixin, TimestampMixin, Base):
    __tablename__ = "businesses"

    name: Mapped[str] = mapped_column(String(120))
    description: Mapped[str] = mapped_column(Text, default="")
    address: Mapped[str] = mapped_column(String(300), default="")
    contact_phone: Mapped[str | None] = mapped_column(String(20))
    timezone: Mapped[str] = mapped_column(String(64), default="Africa/Nairobi")
    # Region used to read local phone numbers such as 0712 345 678.
    country: Mapped[str] = mapped_column(String(2), default="KE")
    currency: Mapped[str] = mapped_column(String(3), default="KES")
    slot_minutes: Mapped[int] = mapped_column(default=30)
    # How many appointments can run at the same time (chairs, rooms, staff).
    capacity: Mapped[int] = mapped_column(default=1)
    twilio_number: Mapped[str | None] = mapped_column(String(20), unique=True)
    # Which alerts the team wants. A caller asking for a person is always announced.
    notify_calls: Mapped[bool] = mapped_column(default=True, server_default=true())
    notify_bookings: Mapped[bool] = mapped_column(default=True, server_default=true())


class OperatingHours(IdMixin, TenantMixin, Base):
    __tablename__ = "operating_hours"
    __table_args__ = (
        CheckConstraint("weekday BETWEEN 0 AND 6", name="weekday_range"),
        CheckConstraint("closes_at > opens_at", name="closes_after_opens"),
    )

    weekday: Mapped[int]  # Monday is 0. Two rows for one day means a break between them.
    opens_at: Mapped[time] = mapped_column(Time)
    closes_at: Mapped[time] = mapped_column(Time)


class Service(IdMixin, TenantMixin, TimestampMixin, Base):
    __tablename__ = "services"

    name: Mapped[str] = mapped_column(String(120))
    description: Mapped[str] = mapped_column(Text, default="")
    duration_minutes: Mapped[int]
    price: Mapped[Decimal | None] = mapped_column(Numeric(12, 2))
    active: Mapped[bool] = mapped_column(default=True)


class Faq(IdMixin, TenantMixin, TimestampMixin, Base):
    __tablename__ = "faqs"

    question: Mapped[str] = mapped_column(String(300))
    answer: Mapped[str] = mapped_column(Text)


class AgentConfig(TimestampMixin, Base):
    __tablename__ = "agent_configs"

    business_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey("businesses.id", ondelete="CASCADE"), primary_key=True
    )
    enabled: Mapped[bool] = mapped_column(default=True)
    agent_name: Mapped[str] = mapped_column(String(60), default="Sauti")
    greeting: Mapped[str] = mapped_column(String(400), default="")
    greeting_sw: Mapped[str] = mapped_column(String(400), default="")
    default_language: Mapped[str] = mapped_column(String(2), default="en")
    kiswahili_enabled: Mapped[bool] = mapped_column(default=True, server_default=true())
    voice: Mapped[str] = mapped_column(String(20), default="default")
    knowledge: Mapped[str] = mapped_column(Text, default="")
    escalation_phone: Mapped[str | None] = mapped_column(String(20))
