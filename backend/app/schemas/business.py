import uuid
from datetime import datetime, time
from decimal import Decimal
from typing import Literal
from zoneinfo import ZoneInfo, available_timezones

from pydantic import Field, field_validator, model_validator

from app.schemas.common import ApiModel, Language, LongText, PhoneInput, RequestModel, Text120

# A fixed list, because Twilio drops the whole call when a voice name is wrong.
VoiceChoice = Literal["default", "aoede", "joanna"]


class BusinessOut(ApiModel):
    id: uuid.UUID
    name: str
    description: str
    address: str
    contact_phone: str | None
    timezone: str
    country: str
    currency: str
    slot_minutes: int
    capacity: int
    twilio_number: str | None
    notify_calls: bool
    notify_bookings: bool
    updated_at: datetime


class BusinessUpdate(RequestModel):
    name: Text120 | None = None
    description: LongText | None = None
    address: str | None = Field(None, max_length=300)
    contact_phone: PhoneInput | None = None
    timezone: str | None = None
    slot_minutes: int | None = Field(None, ge=5, le=240)
    capacity: int | None = Field(None, ge=1, le=100)
    notify_calls: bool | None = None
    notify_bookings: bool | None = None

    @field_validator("timezone")
    @classmethod
    def known_timezone(cls, value: str | None) -> str | None:
        if value is not None:
            if value not in available_timezones():
                raise ValueError("Unknown timezone.")
            ZoneInfo(value)
        return value


class HoursInterval(ApiModel):
    weekday: int = Field(ge=0, le=6, description="Monday is 0")
    opens_at: time
    closes_at: time

    @model_validator(mode="after")
    def ordered(self) -> "HoursInterval":
        if self.closes_at <= self.opens_at:
            raise ValueError("closes_at must be later than opens_at.")
        return self


class HoursUpdate(RequestModel):
    hours: list[HoursInterval] = Field(max_length=28)

    @model_validator(mode="after")
    def no_overlaps(self) -> "HoursUpdate":
        ordered = sorted(self.hours, key=lambda h: (h.weekday, h.opens_at))
        for a, b in zip(ordered, ordered[1:], strict=False):
            if a.weekday == b.weekday and b.opens_at < a.closes_at:
                raise ValueError("Opening hours overlap.")
        return self


class ServiceCreate(RequestModel):
    name: Text120
    description: LongText = ""
    duration_minutes: int = Field(ge=5, le=720)
    price: Decimal | None = Field(None, ge=0, max_digits=12, decimal_places=2)


class ServiceUpdate(RequestModel):
    name: Text120 | None = None
    description: LongText | None = None
    duration_minutes: int | None = Field(None, ge=5, le=720)
    price: Decimal | None = Field(None, ge=0, max_digits=12, decimal_places=2)
    active: bool | None = None


class ServiceOut(ApiModel):
    id: uuid.UUID
    name: str
    description: str
    duration_minutes: int
    price: Decimal | None
    active: bool


class FaqIn(RequestModel):
    question: str = Field(min_length=1, max_length=300)
    answer: str = Field(min_length=1, max_length=2000)


class FaqOut(ApiModel):
    id: uuid.UUID
    question: str
    answer: str


class AgentOut(ApiModel):
    enabled: bool
    agent_name: str
    greeting: str
    greeting_sw: str
    default_language: Language
    kiswahili_enabled: bool
    voice: VoiceChoice
    knowledge: str
    escalation_phone: str | None
    updated_at: datetime


class AgentUpdate(RequestModel):
    enabled: bool | None = None
    agent_name: str | None = Field(None, min_length=1, max_length=60)
    greeting: str | None = Field(None, max_length=400)
    greeting_sw: str | None = Field(None, max_length=400)
    default_language: Language | None = None
    kiswahili_enabled: bool | None = None
    voice: VoiceChoice | None = None
    knowledge: str | None = Field(None, max_length=20000)
    escalation_phone: PhoneInput | None = None
