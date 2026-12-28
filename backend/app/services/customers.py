import uuid

from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import AppError, ConflictError
from app.core.phone import normalize_phone
from app.models import Business, Customer
from app.repositories.base import TenantRepository


class CustomerService:
    def __init__(self, session: AsyncSession, business: Business):
        self.session = session
        self.business = business
        self.repo = TenantRepository(session, business.id, Customer)

    def phone(self, value: str) -> str:
        try:
            return normalize_phone(value, self.business.country)
        except ValueError as exc:
            raise AppError(str(exc), code="invalid_phone") from exc

    async def create(self, **values: object) -> Customer:
        values["phone"] = self.phone(str(values["phone"]))
        return await self._save(self.repo.add(**values))

    async def update(self, id_: uuid.UUID, changes: dict) -> Customer:
        customer = await self.repo.get(id_)
        if changes.get("phone"):
            changes["phone"] = self.phone(changes["phone"])
        for field, value in changes.items():
            setattr(customer, field, value)
        await self._save(self.session.flush())
        await self.session.refresh(customer)
        return customer

    async def _save(self, operation):
        try:
            return await operation
        except IntegrityError as exc:
            await self.session.rollback()
            raise ConflictError("A customer with this phone number already exists.") from exc

    async def get_or_create(self, phone: str) -> Customer:
        """Find a caller's record, or start one. Safe when two calls arrive together."""
        await self.session.execute(
            insert(Customer)
            .values(
                id=uuid.uuid4(),
                business_id=self.business.id,
                phone=phone,
                name="",
                notes="",
                language="en",
            )
            .on_conflict_do_nothing(constraint="uq_customers_phone")
        )
        customer = await self.repo.first(Customer.phone == phone)
        assert customer is not None
        return customer
