import asyncio
import logging
import uuid
from contextlib import asynccontextmanager, suppress

from fastapi import APIRouter, FastAPI
from fastapi.middleware.cors import CORSMiddleware
from sqlalchemy import text

from app.agents.chat_model import ChatModel
from app.agents.llm import ClaudeModel
from app.api import voice
from app.api.deps import DbSession
from app.api.v1 import auth, business, calls, customers, devices, live
from app.api.website import Website
from app.core.config import get_settings
from app.core.errors import register_error_handlers
from app.services.events import bus
from app.services.push import push_to_team
from app.workers.jobs import BackgroundTasks, run_forever

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI):
    if problem := get_settings().model_problem:
        logger.error("The agent cannot answer calls: %s. See the README.", problem)
    use_claude = get_settings().llm_provider == "anthropic"
    app.state.llm = ClaudeModel() if use_claude else ChatModel()
    app.state.background = BackgroundTasks()

    def push(business_id: uuid.UUID, message: dict) -> None:
        if message["type"] == "notification.created":
            app.state.background.spawn(push_to_team(business_id, message["data"]))

    if get_settings().service_account:
        bus.listeners.append(push)
    elif get_settings().firebase_service_account.get_secret_value():
        logger.error("Push notifications are off: FIREBASE_SERVICE_ACCOUNT is not a key file.")
    jobs = asyncio.create_task(run_forever()) if get_settings().run_background_jobs else None
    yield
    if push in bus.listeners:
        bus.listeners.remove(push)
    if jobs:
        jobs.cancel()
        with suppress(asyncio.CancelledError):
            await jobs
    await app.state.background.drain()


def create_app() -> FastAPI:
    settings = get_settings()
    logging.basicConfig(
        level=settings.log_level, format="%(asctime)s %(levelname)s %(name)s: %(message)s"
    )
    app = FastAPI(
        title="SautiDesk AI",
        version="0.1.0",
        description="The shared backend for the web dashboard, Android app and phone agent.",
        lifespan=lifespan,
    )
    app.add_middleware(
        CORSMiddleware,
        allow_origins=settings.cors_origin_list,
        allow_methods=["*"],
        allow_headers=["Authorization", "Content-Type"],
    )
    register_error_handlers(app)

    v1 = APIRouter(prefix="/api/v1")
    for module in (auth, business, customers, calls, devices, live):
        v1.include_router(module.router)
    app.include_router(v1)
    app.include_router(voice.router)

    @app.get("/health", tags=["health"])
    async def health():
        return {"status": "ok"}

    @app.get("/ready", tags=["health"])
    async def ready(session: DbSession):
        await session.execute(text("SELECT 1"))
        return {"status": "ok"}

    if settings.web_dir:  # Last, because it answers every address that is left.
        app.mount("/", Website(directory=settings.web_dir, html=True))
    return app


app = create_app()
