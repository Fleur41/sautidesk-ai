"""Try the real settings and say what is wrong: python -m scripts.check

Sends one short request to the model. Keys are never printed.
"""

import asyncio
import sys
from collections.abc import Awaitable, Callable

import httpx
from alembic.config import Config
from alembic.script import ScriptDirectory
from sqlalchemy import select, text
from twilio.rest import Client

from app.agents.chat_model import ChatModel
from app.agents.llm import ClaudeModel
from app.agents.tools import TOOL_DEFINITIONS
from app.core.config import get_settings
from app.database.session import SessionFactory
from app.models import Business


async def database() -> str:
    async with SessionFactory() as session:
        current = await session.scalar(text("SELECT version_num FROM alembic_version"))
        numbers = list(
            await session.scalars(
                select(Business.twilio_number).where(Business.twilio_number.is_not(None))
            )
        )
    if current != ScriptDirectory.from_config(Config("alembic.ini")).get_current_head():
        raise RuntimeError("Tables are out of date. Run: alembic upgrade head")
    return f"up to date, linked numbers: {', '.join(numbers) or 'none (run scripts.seed)'}"


async def model() -> str:
    settings = get_settings()
    if settings.model_problem:
        raise RuntimeError(settings.model_problem)
    use_claude = settings.llm_provider == "anthropic"
    llm = ClaudeModel() if use_claude else ChatModel()
    async with llm.stream(
        system=[{"type": "text", "text": "You answer phones. Reply in one short sentence."}],
        messages=[{"role": "user", "content": "Hello, can you hear me?"}],
        tools=TOOL_DEFINITIONS,
    ) as stream:
        words = "".join([token async for token in stream.text_stream])
    return f"{settings.agent_model if use_claude else settings.llm_model} said: {words.strip()!r}"


async def twilio() -> str:
    settings = get_settings()
    client = Client(settings.twilio_account_sid, settings.twilio_auth_token.get_secret_value())
    numbers = await asyncio.to_thread(lambda: client.incoming_phone_numbers.list(limit=50))
    wanted = f"{settings.public_base_url}/voice/incoming"
    ready = [n.phone_number for n in numbers if n.voice_url == wanted]
    if not ready:
        raise RuntimeError(
            f"signed in, but none of the account's {len(numbers)} numbers sends calls to {wanted}"
        )
    return f"calls to {', '.join(ready)} reach this server"


async def public_address() -> str:
    url = get_settings().public_base_url
    async with httpx.AsyncClient(timeout=10) as client:
        (await client.get(f"{url}/health")).raise_for_status()
    return f"{url} answers"


CHECKS: dict[str, Callable[[], Awaitable[str]]] = {
    "Database": database,
    "Model": model,
    "Twilio": twilio,
    "Public address": public_address,
}


async def main() -> None:
    failed = False
    for name, check in CHECKS.items():
        try:
            print(f"OK    {name}: {await check()}")
        except Exception as exc:  # Every check should run, whatever the others do.
            failed = True
            print(f"FIX   {name}: {type(exc).__name__}: {str(exc).splitlines()[0][:200]}")
    sys.exit(failed)


if __name__ == "__main__":
    asyncio.run(main())
