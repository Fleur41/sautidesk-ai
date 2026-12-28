import time

import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import rsa

from app.core.config import DEV_JWT_SECRET, Settings, get_settings
from app.core.ratelimit import auth_limiter
from app.integrations import firebase
from tests.conftest import client_for, register


async def test_register_then_login(anonymous):
    tokens = await register(anonymous, "Sam@Example.com")
    assert tokens["user"]["email"] == "sam@example.com"
    login = await anonymous.post(
        "/api/v1/auth/login", json={"email": "SAM@example.com", "password": "correct horse"}
    )
    assert login.status_code == 200
    async with client_for(login.json()) as client:
        assert (await client.get("/auth/me")).json()["role"] == "owner"


async def test_wrong_password_and_unknown_email_look_the_same(anonymous):
    await register(anonymous, "sam@example.com")
    replies = [
        await anonymous.post("/api/v1/auth/login", json={"email": email, "password": "nope"})
        for email in ("sam@example.com", "nobody@example.com")
    ]
    assert [r.status_code for r in replies] == [401, 401]
    assert replies[0].json() == replies[1].json()


async def test_duplicate_email_is_a_conflict(anonymous):
    await register(anonymous, "sam@example.com")
    again = await anonymous.post(
        "/api/v1/auth/register",
        json={
            "email": "sam@example.com",
            "password": "12345678",
            "full_name": "A",
            "business_name": "B",
        },
    )
    assert again.status_code == 409


async def test_logout_invalidates_access_and_refresh_tokens(anonymous):
    tokens = await register(anonymous, "sam@example.com")
    async with client_for(tokens) as client:
        assert (await client.post("/auth/logout")).status_code == 204
        assert (await client.get("/auth/me")).status_code == 401
    refresh = await anonymous.post(
        "/api/v1/auth/refresh", json={"refresh_token": tokens["refresh_token"]}
    )
    assert refresh.status_code == 401


async def test_refresh_token_is_not_an_access_token(anonymous):
    tokens = await register(anonymous, "sam@example.com")
    async with client_for({"access_token": tokens["refresh_token"]}) as client:
        assert (await client.get("/auth/me")).status_code == 401
    good = await anonymous.post(
        "/api/v1/auth/refresh", json={"refresh_token": tokens["refresh_token"]}
    )
    assert good.status_code == 200


async def test_requests_need_a_token(anonymous):
    response = await anonymous.get("/api/v1/dashboard")
    assert response.status_code == 401
    assert response.json()["error"]["code"] == "unauthorized"


async def test_login_is_rate_limited(anonymous):
    body = {"email": "nobody@example.com", "password": "x"}
    codes = [(await anonymous.post("/api/v1/auth/login", json=body)).status_code for _ in range(11)]
    assert codes[-1] == 429


async def test_validation_errors_never_echo_the_password(anonymous):
    response = await anonymous.post(
        "/api/v1/auth/register", json={"email": "not-an-email", "password": "hunter2"}
    )
    assert response.status_code == 422
    assert "hunter2" not in response.text


@pytest.fixture
def firebase_project(monkeypatch):
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)

    class Keys:
        def get_signing_key_from_jwt(self, _):
            return type("Key", (), {"key": key.public_key()})

    monkeypatch.setattr(get_settings(), "firebase_project_id", "sauti-test")
    monkeypatch.setattr(firebase, "_keys", lambda: Keys())

    def sign(signing_key=key, **overrides):
        claims = {
            "iss": "https://securetoken.google.com/sauti-test",
            "aud": "sauti-test",
            "sub": "firebase-uid",
            "email": "fire@example.com",
            "iat": int(time.time()),
            "exp": int(time.time()) + 600,
            **overrides,
        }
        return jwt.encode(claims, signing_key, algorithm="RS256")

    return sign


async def test_firebase_user_registers_then_signs_in(anonymous, firebase_project):
    async with client_for({"access_token": firebase_project()}) as client:
        first = await client.get("/auth/me")
        assert first.json()["error"]["code"] == "registration_required"
        body = {"full_name": "Fire User", "business_name": "Fire Clinic"}
        assert (await client.post("/auth/firebase/register", json=body)).status_code == 201
        assert (await client.get("/auth/me")).json()["email"] == "fire@example.com"


async def test_bad_firebase_tokens_are_refused(anonymous, firebase_project):
    other_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    for token in (
        firebase_project(aud="another-project"),
        firebase_project(exp=int(time.time()) - 10),
        firebase_project(signing_key=other_key),
    ):
        async with client_for({"access_token": token}) as client:
            assert (await client.get("/auth/me")).status_code == 401


def test_unsafe_production_settings_are_refused():
    good = {
        "_env_file": None,
        "environment": "production",
        "jwt_secret": "x" * 40,
        "public_base_url": "https://api.example.com",
        "twilio_validate_signatures": True,
    }
    Settings(**good)
    for bad in (
        {"jwt_secret": DEV_JWT_SECRET},
        {"twilio_validate_signatures": False},
        {"public_base_url": "http://api.example.com"},
        {"llm_model": ""},
        {"llm_base_url": "https://model.example.com/v1"},
        {"llm_base_url": "https://model.example.com/v1", "llm_api_key": "your_gemini_key"},
        {"llm_provider": "anthropic", "anthropic_api_key": ""},
    ):
        with pytest.raises(ValueError) as error:
            Settings(**{**good, **bad})
        assert "input_value" not in str(error.value)


def test_database_addresses_from_hosting_services_are_accepted():
    def url(value: str) -> str:
        return Settings(_env_file=None, database_url=value).database_url

    assert url("postgres://u:p@db/x") == "postgresql+asyncpg://u:p@db/x"
    assert (
        url("postgresql://u:p-pooler.@ep-a-pooler.us-east-1.aws.neon.tech/x")
        == "postgresql+asyncpg://u:p-pooler.@ep-a.us-east-1.aws.neon.tech/x"
    )
    assert (
        url("postgresql://u:p@ep-a.neon.tech/x?sslmode=require&channel_binding=require")
        == "postgresql+asyncpg://u:p@ep-a.neon.tech/x?ssl=require"
    )


async def test_the_sign_in_limit_trusts_the_header_only_when_set(anonymous, monkeypatch):
    async def attempts() -> list[int]:
        auth_limiter.hits.clear()
        body = {"email": "nobody@example.com", "password": "wrong-password"}
        return [
            (
                await anonymous.post("/api/v1/auth/login", json=body, headers={"X-Visitor": str(i)})
            ).status_code
            for i in range(11)
        ]

    assert (await attempts())[-1] == 429  # Made-up addresses do not help.
    monkeypatch.setattr(get_settings(), "client_ip_header", "X-Visitor")
    assert set(await attempts()) == {401}
