"""Any service with an OpenAI-style /chat/completions endpoint: Ollama, Gemini, Groq and others.

The rest of the app keeps conversations as Anthropic-style content blocks. This module translates
them on the way out and turns the reply back into the same shape.
"""

import asyncio
import json
import logging
import uuid
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from dataclasses import dataclass, field
from typing import Any

import httpx

from app.agents.llm import SUMMARY_PROMPT, CallSummary
from app.core.config import get_settings

logger = logging.getLogger(__name__)

# The service is overloaded or restarting, which often passes within a second. 429 is left out: a
# used-up allowance does not come back that fast.
BRIEF_FAILURES = {500, 502, 503, 504}
RETRY_DELAYS = (0.3, 1.0)  # Seconds. Short, because a caller is waiting in silence.


@dataclass
class TextBlock:
    text: str
    type: str = "text"


@dataclass
class ToolUseBlock:
    id: str
    name: str
    input: dict
    raw: dict  # Sent back unchanged: Gemini attaches a signature that it requires on replay.
    type: str = "tool_use"


@dataclass
class Reply:
    content: list
    stop_reason: str


def to_chat_messages(system: list[dict], messages: list[Any]) -> list[dict]:
    chat = [{"role": "system", "content": "\n\n".join(block["text"] for block in system)}]
    for message in messages:
        content = message["content"]
        if isinstance(content, str):
            chat.append({"role": message["role"], "content": content})
        elif message["role"] == "user":
            chat += [
                {"role": "tool", "tool_call_id": b["tool_use_id"], "content": b["content"]}
                for b in content
            ]
        else:
            text = "".join(b.text for b in content if b.type == "text")
            calls = [b.raw for b in content if b.type == "tool_use"]
            chat.append(
                {"role": "assistant", "content": text} | ({"tool_calls": calls} if calls else {})
            )
    return chat


def to_chat_tools(tools: list[dict]) -> list[dict]:
    return [
        {
            "type": "function",
            "function": {
                "name": tool["name"],
                "description": tool["description"],
                "parameters": tool["input_schema"],
            },
        }
        for tool in tools
    ]


@dataclass
class ChatStream:
    response: httpx.Response
    _text: str = ""
    _calls: dict[int, dict] = field(default_factory=dict)
    _finish: str | None = None

    @property
    async def text_stream(self) -> AsyncIterator[str]:
        async for line in self.response.aiter_lines():
            data = line.removeprefix("data:").strip()
            if not line.startswith("data:") or data == "[DONE]":
                continue
            chunk = json.loads(data)
            if "error" in chunk:
                raise ValueError("The model service reported an error mid-reply")
            for choice in chunk.get("choices") or []:
                self._finish = choice.get("finish_reason") or self._finish
                delta = choice.get("delta") or {}
                for part in delta.get("tool_calls") or []:
                    self._add_call(part)
                if text := delta.get("content"):
                    self._text += text
                    yield text

    def _add_call(self, part: dict) -> None:
        call = self._calls.setdefault(
            part.get("index", len(self._calls)),
            {"id": "", "type": "function", "function": {"name": "", "arguments": ""}},
        )
        function = part.get("function") or {}
        call["id"] = part.get("id") or call["id"]
        call["function"]["name"] = function.get("name") or call["function"]["name"]
        call["function"]["arguments"] += function.get("arguments") or ""
        if extra := part.get("extra_content"):
            call["extra_content"] = extra

    async def get_final_message(self) -> Reply:
        if self._finish is None:
            raise ValueError("The model's reply was cut off")
        content: list = [TextBlock(self._text)] if self._text.strip() else []
        if self._finish not in ("stop", "tool_calls"):
            return Reply(content, self._finish)
        for call in self._calls.values():
            call["id"] = call["id"] or f"call_{uuid.uuid4().hex}"
            function = call["function"]
            function["arguments"] = function["arguments"] or "{}"
            arguments = json.loads(function["arguments"])
            content.append(ToolUseBlock(call["id"], function["name"], arguments, call))
        return Reply(content, "tool_use" if self._calls else "end_turn")


class ChatModel:
    def __init__(self) -> None:
        settings = get_settings()
        key = settings.llm_api_key.get_secret_value()
        self.client = httpx.AsyncClient(
            base_url=settings.llm_base_url.rstrip("/") + "/",
            headers={"Authorization": f"Bearer {key}"} if key else {},
            timeout=settings.agent_turn_timeout_seconds,
        )
        self.options: dict = {"model": settings.llm_model}
        if settings.llm_reasoning_effort:
            self.options["reasoning_effort"] = settings.llm_reasoning_effort

    @asynccontextmanager
    async def stream(self, *, system: list[dict], messages: list[Any], tools: list[dict]):
        body = self.options | {
            "messages": to_chat_messages(system, messages),
            "tools": to_chat_tools(tools),
            "stream": True,
        }
        response = await self._send(body, stream=True)
        try:
            yield ChatStream(response)
        finally:
            await response.aclose()

    async def summarize(self, transcript: str) -> CallSummary | None:
        body = self.options | {
            "messages": [
                {"role": "system", "content": SUMMARY_PROMPT},
                {"role": "user", "content": transcript},
            ],
            "response_format": {
                "type": "json_schema",
                "json_schema": {"name": "summary", "schema": CallSummary.model_json_schema()},
            },
        }
        response = await self._send(body, timeout=60)
        choice = response.json()["choices"][0]
        if choice["finish_reason"] != "stop":
            return None
        return CallSummary.model_validate_json(choice["message"]["content"])

    async def _send(self, body: dict, *, stream: bool = False, **options: Any) -> httpx.Response:
        """Send a request, trying again after a brief failure.

        Only the start of a reply is retried. Once text arrives the caller may have heard it, and
        a second attempt would say it twice.
        """
        for delay in (*RETRY_DELAYS, None):
            request = self.client.build_request("POST", "chat/completions", json=body, **options)
            try:
                response = await self.client.send(request, stream=stream)
            except httpx.ConnectError as exc:
                if delay is None:
                    raise
                problem = type(exc).__name__
            else:
                if not response.is_error:
                    return response
                try:
                    await response.aread()
                finally:
                    await response.aclose()
                if delay is None or response.status_code not in BRIEF_FAILURES:
                    break
                problem = str(response.status_code)
            logger.warning("Model service failed (%s), trying again in %ss", problem, delay)
            await asyncio.sleep(delay)
        self._check(response)
        return response

    @staticmethod
    def _check(response: httpx.Response) -> None:
        if response.is_error:
            # 401 is a bad key, 404 an unknown model, 429 a used-up free allowance.
            logger.error("Model service answered %s: %s", response.status_code, response.text[:300])
            response.raise_for_status()
