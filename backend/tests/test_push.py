import json

import httpx
import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from pydantic import SecretStr
from sqlalchemy import select

from app.core.config import get_settings
from app.database.session import SessionFactory
from app.main import app, lifespan
from app.models import Business, Device
from app.services.notifications import notify
from tests.conftest import client_for, register

PHONE, OTHER_PHONE = "installation-one", "installation-two"


@pytest.fixture
async def google(monkeypatch):
    """What Google would have received. Its answers can be set for each phone."""

    class Google(list):
        answers: dict[str, list[httpx.Response]] = {}
        sign_ins = 0

    google = Google()
    google.answers = {}

    def answer(request: httpx.Request) -> httpx.Response:
        if request.url.host == "oauth2.googleapis.com":
            google.sign_ins += 1
            return httpx.Response(200, json={"access_token": "from-google", "expires_in": 3600})
        assert request.url.path == "/v1/projects/sauti-test/messages:send"
        assert request.headers["Authorization"] == "Bearer from-google"
        message = json.loads(request.content)["message"]
        google.append(message)
        planned = google.answers.get(message["fid"])
        return planned.pop(0) if planned else httpx.Response(200, json={"name": "sent"})

    key = rsa.generate_private_key(public_exponent=65537, key_size=2048).private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8,
        serialization.NoEncryption(),
    )
    account = {
        "project_id": "sauti-test",
        "client_email": "server@sauti-test.example",
        "private_key": key.decode(),
    }
    client = httpx.AsyncClient
    monkeypatch.setattr(get_settings(), "firebase_service_account", SecretStr(json.dumps(account)))
    monkeypatch.setattr("app.integrations.push._access", ("", 0))
    monkeypatch.setattr("app.integrations.push.RETRY_AFTER_SECONDS", (0, 0))
    monkeypatch.setattr(
        "app.integrations.push.httpx.AsyncClient",
        lambda **options: client(**{"transport": httpx.MockTransport(answer), **options}),
    )
    async with lifespan(app):
        yield google


async def alert(business_id, type_="missed_call", commit=True) -> None:
    async with SessionFactory() as session:
        business = await session.get_one(Business, business_id)
        notify(session, business, type_, "Missed call", "+254712345678", call_id="c1")
        await (session.commit() if commit else session.rollback())
    await app.state.background.drain(5)


async def add_phone(client, phone=PHONE) -> None:
    assert (await client.put("/devices", json={"installation_id": phone})).status_code == 204


async def phones() -> set[str]:
    async with SessionFactory() as session:
        return set(await session.scalars(select(Device.installation_id)))


async def test_an_alert_reaches_only_the_phones_of_that_business(owner, stranger, clinic, google):
    await add_phone(owner)
    await add_phone(owner)  # The app does this at every start.
    await add_phone(stranger, OTHER_PHONE)
    await alert(clinic["business"].id)
    [message] = google
    assert message["fid"] == PHONE
    assert message["data"] == {
        "type": "missed_call",
        "title": "Missed call",
        "body": "+254712345678",
        "call_id": "c1",
    }
    assert message["android"] == {"priority": "HIGH", "ttl": "86400s"}
    await alert(clinic["business"].id, "appointment_reminder")
    assert google[1]["android"]["ttl"] == "3600s"
    assert google.sign_ins == 1


async def test_nothing_is_sent_for_what_was_not_saved_or_is_muted(owner, clinic, google):
    await add_phone(owner)
    await alert(clinic["business"].id, commit=False)
    await owner.patch("/business", json={"notify_calls": False})
    await alert(clinic["business"].id)
    assert google == []


async def test_signing_out_stops_notifications(owner, clinic, google):
    await add_phone(owner)
    assert (await owner.post("/auth/logout")).status_code == 204
    await alert(clinic["business"].id)
    assert google == []


async def test_a_phone_belongs_to_whoever_signed_in_last(owner, anonymous, clinic, google):
    await add_phone(owner)
    async with client_for(await register(anonymous, "next@example.com")) as other:
        await add_phone(other)
    await alert(clinic["business"].id)
    assert google == []


async def test_a_removed_app_is_forgotten_and_a_busy_google_is_asked_again(owner, clinic, google):
    await add_phone(owner)
    await add_phone(owner, OTHER_PHONE)
    gone = {"error": {"code": 404, "details": [{"errorCode": "UNREGISTERED"}]}}
    google.answers = {
        PHONE: [httpx.Response(404, json=gone)],
        OTHER_PHONE: [httpx.Response(503), httpx.Response(200, json={})],
    }
    await alert(clinic["business"].id)
    assert [message["fid"] for message in google].count(OTHER_PHONE) == 2
    assert await phones() == {OTHER_PHONE}


async def test_a_refusal_keeps_the_phone_and_hides_it_from_the_log(owner, clinic, google, caplog):
    await add_phone(owner)
    google.answers = {PHONE: [httpx.Response(404, json={"error": {}})]}
    await alert(clinic["business"].id)
    assert len(google) == 1 and await phones() == {PHONE}
    assert "HTTP 404" in caplog.text and PHONE not in caplog.text


async def test_devices_need_a_sign_in_and_a_sensible_id(anonymous, owner):
    body = {"installation_id": PHONE}
    assert (await anonymous.put("/api/v1/devices", json=body)).status_code == 401
    assert (await owner.put("/devices", json={"installation_id": "a b"})).status_code == 422


@pytest.mark.parametrize("value", ["", "{", "[]", '{"project_id": "x"}'])
def test_an_incomplete_key_leaves_push_off(monkeypatch, value):
    monkeypatch.setattr(get_settings(), "firebase_service_account", SecretStr(value))
    assert get_settings().service_account is None
