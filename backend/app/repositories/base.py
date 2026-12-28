import uuid
from typing import Any, Generic, TypeVar

from sqlalchemy import ColumnElement, Select, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.core.errors import NotFoundError
from app.schemas.common import PageParams

M = TypeVar("M")


class TenantRepository(Generic[M]):
    """Data access limited to one business.

    Every query starts from `query()`, so a record that belongs to another business looks exactly
    like one that does not exist.
    """

    def __init__(self, session: AsyncSession, business_id: uuid.UUID, model: type[M]):
        self.session = session
        self.business_id = business_id
        self.model: Any = model

    def query(self, *where: ColumnElement[bool]) -> Select[tuple[M]]:
        return select(self.model).where(self.model.business_id == self.business_id, *where)

    async def get(self, id_: uuid.UUID, *options: Any) -> M:
        query = self.query(self.model.id == id_).options(*options)
        row = (await self.session.scalars(query)).one_or_none()
        if row is None:
            raise NotFoundError(f"{self.model.__name__} not found.")
        return row

    async def first(self, *where: ColumnElement[bool]) -> M | None:
        return (await self.session.scalars(self.query(*where).limit(1))).first()

    async def all(self, *where: ColumnElement[bool], order_by: Any = None) -> list[M]:
        query = self.query(*where)
        if order_by is not None:
            query = query.order_by(order_by)
        return list(await self.session.scalars(query))

    async def count(self, *where: ColumnElement[bool]) -> int:
        query = self.query(*where).with_only_columns(func.count(), maintain_column_froms=True)
        return await self.session.scalar(query) or 0

    async def page(
        self, params: PageParams, *where: ColumnElement[bool], order_by: Any
    ) -> dict[str, Any]:
        # The id breaks ties, so equal timestamps cannot shuffle between pages.
        query = (
            self.query(*where)
            .order_by(order_by, self.model.id)
            .offset(params.offset)
            .limit(params.page_size)
        )
        return {
            "items": list(await self.session.scalars(query)),
            "total": await self.count(*where),
            "page": params.page,
            "page_size": params.page_size,
        }

    async def add(self, **values: Any) -> M:
        row = self.model(business_id=self.business_id, **values)
        self.session.add(row)
        await self.session.flush()
        return row
