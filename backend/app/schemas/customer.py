import uuid
from datetime import datetime
from typing import Literal

from pydantic import EmailStr, Field

from app.schemas.business import ServiceOut
from app.schemas.common import (
    ApiModel,
    AwareTime,
    Language,
    LongText,
    PhoneInput,
    RequestModel,
    Text120,
)

AppointmentStatus = Literal["pending", "confirmed", "completed", "cancelled", "no_show"]


class CustomerCreate(RequestModel):
    name: Text120
    phone: PhoneInput
    email: EmailStr | None = None
    language: Language = "en"
    notes: LongText = ""


class CustomerUpdate(RequestModel):
    name: Text120 | None = None
    phone: PhoneInput | None = None
    email: EmailStr | None = None
    language: Language | None = None
    notes: LongText | None = None


class CustomerOut(ApiModel):
    id: uuid.UUID
    name: str
    phone: str
    email: str | None
    language: Language
    notes: str
    created_at: datetime
    updated_at: datetime


class CustomerWithHistory(CustomerOut):
    total_calls: int
    last_call_at: datetime | None


class AppointmentCreate(RequestModel):
    customer_id: uuid.UUID
    service_id: uuid.UUID
    starts_at: AwareTime
    status: Literal["pending", "confirmed"] = "confirmed"
    notes: LongText = ""


class AppointmentUpdate(RequestModel):
    """Send `expected_updated_at` from the cached copy to refuse overwriting a newer change."""

    service_id: uuid.UUID | None = None
    starts_at: AwareTime | None = None
    status: AppointmentStatus | None = None
    notes: LongText | None = None
    expected_updated_at: AwareTime | None = None


class AppointmentOut(ApiModel):
    id: uuid.UUID
    customer: CustomerOut
    service: ServiceOut
    call_id: uuid.UUID | None
    starts_at: datetime
    ends_at: datetime
    status: AppointmentStatus
    source: Literal["staff", "agent"]
    notes: str
    updated_at: datetime


class AvailabilityOut(ApiModel):
    service_id: uuid.UUID
    timezone: str
    slots: list[datetime] = Field(description="Start times, in the business's timezone")
