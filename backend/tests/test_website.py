import httpx
import pytest
from fastapi import FastAPI

from app.api.website import Website


@pytest.fixture
async def site(tmp_path):
    (tmp_path / "assets").mkdir()
    (tmp_path / "assets" / "app-1.js").write_text("app")
    (tmp_path / "index.html").write_text("start page")
    app = FastAPI()
    app.mount("/", Website(directory=tmp_path, html=True))
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://site.test") as client:
        yield client


async def test_pages_of_the_app_open_directly(site):
    for path in ("/", "/calls", "/calls/123"):
        response = await site.get(path)
        assert (response.status_code, response.text) == (200, "start page")
        assert response.headers["cache-control"] == "no-cache"
        assert "frame-ancestors 'none'" in response.headers["content-security-policy"]
    assert "immutable" in (await site.get("/assets/app-1.js")).headers["cache-control"]


async def test_wrong_addresses_are_not_answered_with_the_app(site):
    for path in ("/api/v1/nothing", "/voice/nothing", "/assets/old.js", "/../conftest.py"):
        response = await site.get(path)
        assert response.status_code == 404 or response.text == "start page"
        assert response.status_code == 404 or path.startswith("/..")
