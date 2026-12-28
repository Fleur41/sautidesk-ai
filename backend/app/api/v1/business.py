import uuid

from fastapi import APIRouter
from sqlalchemy import delete

from app.api.deps import CurrentBusiness, DbSession, OwnerOnly
from app.core.errors import AppError
from app.core.phone import normalize_phone
from app.models import AgentConfig, Business, Faq, OperatingHours, Service
from app.repositories.base import TenantRepository
from app.schemas.business import (
    AgentOut,
    AgentUpdate,
    BusinessOut,
    BusinessUpdate,
    FaqIn,
    FaqOut,
    HoursInterval,
    HoursUpdate,
    ServiceCreate,
    ServiceOut,
    ServiceUpdate,
)

router = APIRouter()

# Columns a client may clear by sending null. For the rest, null means "leave unchanged".
CLEARABLE = {"contact_phone", "escalation_phone", "price"}


def apply_changes(row: object, changes: dict, country: str) -> None:
    for field, value in changes.items():
        if value is None and field not in CLEARABLE:
            continue
        if value is not None and field in ("contact_phone", "escalation_phone"):
            try:
                value = normalize_phone(value, country)
            except ValueError as exc:
                raise AppError(str(exc), code="invalid_phone") from exc
        setattr(row, field, value)


async def save(session, row):
    await session.commit()
    await session.refresh(row)
    return row


@router.get("/business", response_model=BusinessOut, tags=["business"])
async def read_business(business: CurrentBusiness):
    return business


@router.patch("/business", response_model=BusinessOut, tags=["business"], dependencies=[OwnerOnly])
async def update_business(body: BusinessUpdate, business: CurrentBusiness, session: DbSession):
    apply_changes(business, body.model_dump(exclude_unset=True), business.country)
    return await save(session, business)


async def load_hours(session, business: Business):
    repo = TenantRepository(session, business.id, OperatingHours)
    return list(
        await session.scalars(
            repo.query().order_by(OperatingHours.weekday, OperatingHours.opens_at)
        )
    )


@router.get("/business/hours", response_model=list[HoursInterval], tags=["business"])
async def read_hours(business: CurrentBusiness, session: DbSession):
    return await load_hours(session, business)


@router.put(
    "/business/hours",
    response_model=list[HoursInterval],
    tags=["business"],
    dependencies=[OwnerOnly],
)
async def replace_hours(body: HoursUpdate, business: CurrentBusiness, session: DbSession):
    """Replace the whole week. A day with no entry is closed."""
    await session.execute(delete(OperatingHours).where(OperatingHours.business_id == business.id))
    session.add_all(
        OperatingHours(business_id=business.id, **interval.model_dump()) for interval in body.hours
    )
    await session.commit()
    return await load_hours(session, business)


@router.get("/business/faqs", response_model=list[FaqOut], tags=["business"])
async def list_faqs(business: CurrentBusiness, session: DbSession):
    return await TenantRepository(session, business.id, Faq).all(order_by=Faq.created_at)


@router.post(
    "/business/faqs",
    response_model=FaqOut,
    status_code=201,
    tags=["business"],
    dependencies=[OwnerOnly],
)
async def create_faq(body: FaqIn, business: CurrentBusiness, session: DbSession):
    faq = await TenantRepository(session, business.id, Faq).add(**body.model_dump())
    return await save(session, faq)


@router.put(
    "/business/faqs/{faq_id}", response_model=FaqOut, tags=["business"], dependencies=[OwnerOnly]
)
async def update_faq(faq_id: uuid.UUID, body: FaqIn, business: CurrentBusiness, session: DbSession):
    faq = await TenantRepository(session, business.id, Faq).get(faq_id)
    faq.question, faq.answer = body.question, body.answer
    return await save(session, faq)


@router.delete(
    "/business/faqs/{faq_id}", status_code=204, tags=["business"], dependencies=[OwnerOnly]
)
async def delete_faq(faq_id: uuid.UUID, business: CurrentBusiness, session: DbSession):
    await session.delete(await TenantRepository(session, business.id, Faq).get(faq_id))
    await session.commit()


@router.get("/services", response_model=list[ServiceOut], tags=["services"])
async def list_services(
    business: CurrentBusiness, session: DbSession, include_inactive: bool = False
):
    where = () if include_inactive else (Service.active,)
    return await TenantRepository(session, business.id, Service).all(*where, order_by=Service.name)


@router.post(
    "/services",
    response_model=ServiceOut,
    status_code=201,
    tags=["services"],
    dependencies=[OwnerOnly],
)
async def create_service(body: ServiceCreate, business: CurrentBusiness, session: DbSession):
    service = await TenantRepository(session, business.id, Service).add(**body.model_dump())
    return await save(session, service)


@router.patch(
    "/services/{service_id}",
    response_model=ServiceOut,
    tags=["services"],
    dependencies=[OwnerOnly],
)
async def update_service(
    service_id: uuid.UUID, body: ServiceUpdate, business: CurrentBusiness, session: DbSession
):
    """Set `active` to false to retire a service. Past appointments keep pointing to it."""
    service = await TenantRepository(session, business.id, Service).get(service_id)
    apply_changes(service, body.model_dump(exclude_unset=True), business.country)
    return await save(session, service)


@router.get("/agent", response_model=AgentOut, tags=["agent"])
async def read_agent(business: CurrentBusiness, session: DbSession):
    return await session.get_one(AgentConfig, business.id)


@router.patch("/agent", response_model=AgentOut, tags=["agent"], dependencies=[OwnerOnly])
async def update_agent(body: AgentUpdate, business: CurrentBusiness, session: DbSession):
    """Changes apply from the next call."""
    agent = await session.get_one(AgentConfig, business.id)
    apply_changes(agent, body.model_dump(exclude_unset=True), business.country)
    if agent.default_language == "sw" and not agent.kiswahili_enabled:
        raise AppError(
            "Turn Kiswahili on, or make English the first language.", code="language_off"
        )
    return await save(session, agent)
