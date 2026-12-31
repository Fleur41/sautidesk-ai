"""Tests run against a real PostgreSQL. TEST_DATABASE_URL points to one; without it, an embedded
server is started. Every table is emptied between tests, so never point it at data you need."""

import logging
import os
import subprocess
import sys
import tempfile
from datetime import datetime, time, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

BACKEND = Path(__file__).parent.parent
_server = None
if not os.environ.get("TEST_DATABASE_URL"):
    import pgserver

    # It logs while shutting down, after pytest has closed the output streams.
    logging.getLogger("pgserver").setLevel(logging.CRITICAL)

    _dir = tempfile.mkdtemp(prefix="sautidesk-pg-")
    _server = pgserver.get_server(_dir, cleanup_mode="delete")
    os.environ["TEST_DATABASE_URL"] = _server.get_uri()

os.environ.update(
    ENVIRONMENT="test",
    DATABASE_URL=os.environ["TEST_DATABASE_URL"],
    PUBLIC_BASE_URL="https://voice.test",
    TWILIO_AUTH_TOKEN="test-auth-token",
    TWILIO_ACCOUNT_SID="",
    TWILIO_VALIDATE_SIGNATURES="true",
    ANTHROPIC_API_KEY="test-key-never-used",
    FIREBASE_PROJECT_ID="",
    FIREBASE_SERVICE_ACCOUNT="",
    KISWAHILI_ENABLED="true",
    RUN_BACKGROUND_JOBS="false",
    BREVO_API_KEY="",
    EMAIL_FROM="",
)

import httpx  # noqa: E402
import pytest  # noqa: E402
from sqlalchemy import text  # noqa: E402

from app.core.ratelimit import auth_limiter, reset_email_limiter  # noqa: E402
from app.database.session import Base, SessionFactory, engine  # noqa: E402
from app.main import app  # noqa: E402
from app.models import AgentConfig, Business, Customer, Service  # noqa: E402
from app.workers.jobs import BackgroundTasks  # noqa: E402

NAIROBI = ZoneInfo("Africa/Nairobi")
CALLER = "+254712345678"
TWILIO_NUMBER = "+14155550100"


def next_monday(hour: int = 10, minute: int = 0) -> datetime:
    today = datetime.now(NAIROBI).date()
    day = today + timedelta(days=7 - today.weekday())
    return datetime.combine(day, time(hour, minute), NAIROBI)


@pytest.fixture(scope="session", autouse=True)
def schema():
    subprocess.run(
        [sys.executable, "-m", "alembic", "upgrade", "head"],
        cwd=BACKEND,
        check=True,
        capture_output=True,
    )


@pytest.fixture(autouse=True)
async def clean():
    auth_limiter.hits.clear()
    reset_email_limiter.hits.clear()
    app.state.background = BackgroundTasks()
    yield
    await app.state.background.drain(5)
    async with engine.begin() as connection:
        tables = ", ".join(table.name for table in Base.metadata.sorted_tables)
        await connection.execute(text(f"TRUNCATE {tables} RESTART IDENTITY CASCADE"))


@pytest.fixture
async def anonymous():
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://api") as client:
        yield client


async def register(client: httpx.AsyncClient, email: str) -> dict:
    response = await client.post(
        "/api/v1/auth/register",
        json={
            "email": email,
            "password": "correct horse",
            "full_name": "Sam Owner",
            "business_name": f"Clinic of {email}",
        },
    )
    assert response.status_code == 201, response.text
    return response.json()


def client_for(tokens: dict) -> httpx.AsyncClient:
    return httpx.AsyncClient(
        transport=httpx.ASGITransport(app=app),
        base_url="http://api/api/v1",
        headers={"Authorization": f"Bearer {tokens['access_token']}"},
    )


@pytest.fixture
async def owner(anonymous):
    async with client_for(await register(anonymous, "owner@example.com")) as client:
        yield client


@pytest.fixture
async def stranger(anonymous):
    """The owner of a different business."""
    async with client_for(await register(anonymous, "stranger@example.com")) as client:
        yield client


@pytest.fixture
async def clinic(owner) -> dict:
    """The owner's business with a phone number, one 30-minute service and one customer."""
    business_id = (await owner.get("/business")).json()["id"]
    async with SessionFactory() as session:
        business = await session.get_one(Business, business_id)
        business.twilio_number = TWILIO_NUMBER
        service = Service(
            business_id=business.id, name="Consultation", duration_minutes=30, price=2000
        )
        customer = Customer(business_id=business.id, name="Grace Wanjiku", phone="+254700000001")
        session.add_all([service, customer])
        await session.commit()
        return {"business": business, "service": service, "customer": customer}


async def set_agent(business_id, **values) -> None:
    async with SessionFactory() as session:
        agent = await session.get_one(AgentConfig, business_id)
        for field, value in values.items():
            setattr(agent, field, value)
        await session.commit()
