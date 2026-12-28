import json
from datetime import timedelta

import httpx
import pytest
from pydantic import SecretStr

from app.core.config import get_settings
from app.core.security import create_token
from app.main import app
from tests.conftest import client_for, register

FORGOT, RESET, LOGIN = (
    f"/api/v1/auth/{path}" for path in ("password/forgot", "password/reset", "login")
)


@pytest.fixture
def mailbox(monkeypatch):
    """What Brevo would have received. Setting its status makes it refuse."""

    class Mailbox(list):
        status = 201

    sent = Mailbox()

    def brevo(request: httpx.Request) -> httpx.Response:
        assert request.headers["api-key"] == "brevo-key"
        sent.append(json.loads(request.content))
        return httpx.Response(sent.status)

    client = httpx.AsyncClient
    monkeypatch.setattr(get_settings(), "brevo_api_key", SecretStr("brevo-key"))
    monkeypatch.setattr(get_settings(), "email_from", "desk@example.com")
    monkeypatch.setattr(
        "app.integrations.email.httpx.AsyncClient",
        lambda **options: client(**{"transport": httpx.MockTransport(brevo), **options}),
    )
    return sent


async def ask(client: httpx.AsyncClient, email: str) -> httpx.Response:
    response = await client.post(FORGOT, json={"email": email})
    await app.state.background.drain(5)
    return response


async def test_a_link_changes_the_password_once_and_signs_out_everywhere(anonymous, mailbox):
    tokens = await register(anonymous, "sam@example.com")
    assert (await ask(anonymous, "Sam@Example.com")).status_code == 202
    [mail] = mailbox
    assert mail["to"] == [{"email": "sam@example.com"}]
    address, token = next(line for line in mail["textContent"].splitlines() if "#" in line).split(
        "#"
    )
    assert address == "http://localhost:5173/reset-password"

    short = await anonymous.post(RESET, json={"token": token, "password": "short"})
    assert short.status_code == 422
    body = {"token": token, "password": "a new password"}
    assert (await anonymous.post(RESET, json=body)).status_code == 204
    again = await anonymous.post(RESET, json=body)
    assert (again.status_code, again.json()["error"]["code"]) == (400, "invalid_link")

    async with client_for(tokens) as client:
        assert (await client.get("/auth/me")).status_code == 401
    for password, status in (("correct horse", 401), ("a new password", 200)):
        login = await anonymous.post(LOGIN, json={"email": "sam@example.com", "password": password})
        assert login.status_code == status


async def test_unknown_accounts_get_the_same_reply_and_no_email(anonymous, mailbox):
    await register(anonymous, "sam@example.com")
    known, unknown = [await ask(anonymous, f"{name}@example.com") for name in ("sam", "nobody")]
    assert (known.status_code, known.content) == (unknown.status_code, unknown.content)
    assert len(mailbox) == 1


async def test_a_mailbox_cannot_be_flooded(anonymous, mailbox):
    await register(anonymous, "sam@example.com")
    assert {(await ask(anonymous, "sam@example.com")).status_code for _ in range(5)} == {202}
    assert len(mailbox) == 3


async def test_other_and_expired_tokens_do_not_reset_a_password(anonymous):
    tokens = await register(anonymous, "sam@example.com")
    expired = create_token("reset", tokens["user"]["id"], timedelta(minutes=-1), ver=0)
    for token in (tokens["access_token"], tokens["refresh_token"], expired, "nonsense"):
        response = await anonymous.post(RESET, json={"token": token, "password": "a new password"})
        assert response.json()["error"]["code"] == "invalid_link"
    async with client_for(
        {"access_token": create_token("reset", tokens["user"]["id"], timedelta(minutes=5), ver=0)}
    ) as client:
        assert (await client.get("/auth/me")).status_code == 401


async def test_a_refused_email_is_logged_without_personal_details(anonymous, mailbox, caplog):
    await register(anonymous, "sam@example.com")
    mailbox.status = 401
    assert (await ask(anonymous, "sam@example.com")).status_code == 202
    assert "HTTP 401" in caplog.text
    assert "sam@example.com" not in caplog.text and "reset-password#" not in caplog.text


async def test_without_an_email_service_the_reply_says_what_to_do(anonymous):
    response = await ask(anonymous, "sam@example.com")
    assert response.status_code == 503
    assert response.json()["error"]["code"] == "email_not_configured"
