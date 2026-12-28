import uuid
from datetime import date, datetime
from typing import Annotated, Literal

from fastapi import APIRouter, Query
from sqlalchemy import or_

from app.api.deps import CurrentBusiness, DbSession, Paging
from app.models import Appointment, Customer, Service
from app.repositories.base import TenantRepository
from app.schemas.common import AwareTime, Page
from app.schemas.customer import (
    AppointmentCreate,
    AppointmentOut,
    AppointmentStatus,
    AppointmentUpdate,
    AvailabilityOut,
    CustomerCreate,
    CustomerOut,
    CustomerUpdate,
)
from app.services.booking import BookingService
from app.services.customers import CustomerService

router = APIRouter()


@router.get("/customers", response_model=Page[CustomerOut], tags=["customers"])
async def list_customers(
    business: CurrentBusiness,
    session: DbSession,
    paging: Paging,
    q: Annotated[str | None, Query(max_length=100, description="Name, phone or email")] = None,
    sort: Literal["name", "-created_at"] = "name",
):
    where = []
    if q and q.strip():
        term = q.strip()
        where.append(
            or_(
                *(
                    column.icontains(term, autoescape=True)
                    for column in (Customer.name, Customer.phone, Customer.email)
                )
            )
        )
    order = Customer.name if sort == "name" else Customer.created_at.desc()
    return await TenantRepository(session, business.id, Customer).page(
        paging, *where, order_by=order
    )


@router.post("/customers", response_model=CustomerOut, status_code=201, tags=["customers"])
async def create_customer(body: CustomerCreate, business: CurrentBusiness, session: DbSession):
    customer = await CustomerService(session, business).create(**body.model_dump())
    await session.commit()
    return customer


@router.get("/customers/{customer_id}", response_model=CustomerOut, tags=["customers"])
async def read_customer(customer_id: uuid.UUID, business: CurrentBusiness, session: DbSession):
    return await TenantRepository(session, business.id, Customer).get(customer_id)


@router.patch("/customers/{customer_id}", response_model=CustomerOut, tags=["customers"])
async def update_customer(
    customer_id: uuid.UUID, body: CustomerUpdate, business: CurrentBusiness, session: DbSession
):
    changes = {
        field: value
        for field, value in body.model_dump(exclude_unset=True).items()
        if value is not None or field == "email"
    }
    customer = await CustomerService(session, business).update(customer_id, changes)
    await session.commit()
    return customer


@router.get("/appointments", response_model=Page[AppointmentOut], tags=["appointments"])
async def list_appointments(
    business: CurrentBusiness,
    session: DbSession,
    paging: Paging,
    starts_from: AwareTime | None = None,
    starts_before: AwareTime | None = None,
    status: Annotated[list[AppointmentStatus] | None, Query()] = None,
    customer_id: uuid.UUID | None = None,
    sort: Literal["starts_at", "-starts_at"] = "starts_at",
):
    where = []
    if starts_from:
        where.append(Appointment.starts_at >= starts_from)
    if starts_before:
        where.append(Appointment.starts_at < starts_before)
    if status:
        where.append(Appointment.status.in_(status))
    if customer_id:
        where.append(Appointment.customer_id == customer_id)
    order = Appointment.starts_at if sort == "starts_at" else Appointment.starts_at.desc()
    return await TenantRepository(session, business.id, Appointment).page(
        paging, *where, order_by=order
    )


@router.get("/appointments/availability", response_model=AvailabilityOut, tags=["appointments"])
async def availability(
    service_id: uuid.UUID, day: date, business: CurrentBusiness, session: DbSession
):
    booking = BookingService(session, business)
    service = await TenantRepository(session, business.id, Service).get(service_id)
    slots: list[datetime] = await booking.available_slots(service, day)
    return {"service_id": service.id, "timezone": business.timezone, "slots": slots}


@router.post("/appointments", response_model=AppointmentOut, status_code=201, tags=["appointments"])
async def create_appointment(
    body: AppointmentCreate, business: CurrentBusiness, session: DbSession
):
    customer = await TenantRepository(session, business.id, Customer).get(body.customer_id)
    service = await TenantRepository(session, business.id, Service).get(body.service_id)
    appointment = await BookingService(session, business).book(
        customer=customer,
        service=service,
        starts_at=body.starts_at,
        status=body.status,
        notes=body.notes,
    )
    await session.commit()
    return appointment


@router.get("/appointments/{appointment_id}", response_model=AppointmentOut, tags=["appointments"])
async def read_appointment(
    appointment_id: uuid.UUID, business: CurrentBusiness, session: DbSession
):
    return await TenantRepository(session, business.id, Appointment).get(appointment_id)


@router.patch(
    "/appointments/{appointment_id}", response_model=AppointmentOut, tags=["appointments"]
)
async def update_appointment(
    appointment_id: uuid.UUID,
    body: AppointmentUpdate,
    business: CurrentBusiness,
    session: DbSession,
):
    """Move, confirm, complete or cancel. Cancelling keeps the record for the history."""
    appointment = await BookingService(session, business).update(
        appointment_id, **body.model_dump()
    )
    await session.commit()
    return appointment
