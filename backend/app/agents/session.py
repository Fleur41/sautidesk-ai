"""One live phone conversation over Twilio ConversationRelay.

Twilio turns speech into text and text into speech. This class receives what the caller said, runs
the model and its tools, and streams the reply back as it is written.

Three rules shape the code:

* The conversation history is append-only. The model rejects a history whose earlier messages were
  edited, so an interruption is added as a note on the next message.
* A tool call and its result are recorded together even if the caller interrupts. Otherwise a
  booking could be saved without the model knowing about it.
* Speech goes out one whole sentence at a time, so a false "you are booked" is stopped unspoken.
"""

import asyncio
import json
import logging
import uuid
from collections.abc import Awaitable, Callable
from typing import Any

import anthropic
import httpx
from fastapi import WebSocketDisconnect
from sqlalchemy.orm import selectinload

from app.agents.claims import is_false_claim, split_sentences
from app.agents.llm import LanguageModel
from app.agents.phrases import PHRASES
from app.agents.tools import TOOL_DEFINITIONS, ToolContext, run_tool
from app.core.config import get_settings
from app.integrations.twilio import LOCALES
from app.models import Call, CallMessage
from app.services.events import queue_event

logger = logging.getLogger(__name__)

MAX_STEPS = 8  # Model requests per caller turn.
MAX_FAILURES = 2  # Failed turns in a row before we give up and alert the team.
KEYPAD_LANGUAGES = {"1": "en", "2": "sw"}

UNHEARD = (
    "The caller did not hear the end of your last reply, because it said a change was saved before "
    "it was. Tell them the real result."
)

# Calls connected to this process, so the team can join in. See POST /calls/{id}/say.
LIVE_SESSIONS: dict[uuid.UUID, "CallSession"] = {}

Send = Callable[[dict], Awaitable[None]]


class CallSession:
    def __init__(
        self,
        *,
        ctx: ToolContext,
        llm: LanguageModel,
        send: Send,
        system: list[dict],
        business_name: str,
        agent_name: str,
        greetings: dict[str, str],
    ):
        self.ctx = ctx
        self.llm = llm
        self.send = send
        self.system = system
        self.names = {"business": business_name, "agent": agent_name}
        self.greetings = greetings
        self.messages: list[Any] = []
        self.ended = asyncio.Event()
        self._turn: asyncio.Task | None = None
        self._closing: asyncio.Task | None = None
        self._notes: list[str] = []
        self._failures = 0
        self._log: asyncio.Queue[tuple[str, str] | None] = asyncio.Queue()
        self._logger = asyncio.create_task(self._write_log())

    # --- Events from Twilio ---------------------------------------------------------------------

    async def greet(self) -> None:
        language = self.ctx.language
        greeting = self.greetings.get(language) or self._phrase("greeting")
        await self._say(greeting)
        for other in self.ctx.languages:
            if other != language:
                await self._say(self._phrase("other_language", other), language=other)
        # The model has to know what was said, but a conversation must open with a user message.
        self._notes.append(f'The caller heard this greeting: "{greeting}"')

    async def handle(self, event: dict) -> None:
        match event.get("type"):
            case "prompt" if event.get("last"):
                text = str(event.get("voicePrompt") or "").strip()
                if text:
                    await self._caller_said(text)
            case "interrupt":
                await self._interrupted(str(event.get("utteranceUntilInterrupt") or ""))
            case "dtmf":
                await self._key_pressed(str(event.get("digit") or ""))
            case "error":
                logger.error("Twilio error on %s: %s", self.ctx.call_id, event.get("description"))

    async def close(self) -> None:
        """Stop work and finish writing the transcript. The call is over."""
        await self._cancel(self._closing)
        await self._cancel(self._turn)
        self._log.put_nowait(None)
        await self._logger

    async def say_goodbye(self, phrase: str) -> None:
        await self._cancel(self._turn)
        text = self._phrase(phrase)
        await self._say(text)
        await self._hang_up_after(text)

    async def staff_says(self, text: str) -> bool:
        """Speak a line typed by the team, in place of whatever the agent was saying."""
        if self.ctx.next_step == "transfer" or self.ended.is_set():
            return False
        await self._cancel(self._closing)
        self.ctx.next_step = None
        await self._cancel(self._turn)
        try:
            await self._say(text, record=False)
        except (RuntimeError, WebSocketDisconnect):
            return False  # The caller hung up a moment ago.
        self._record("staff", text)
        self._notes.append(f'A team member joined in and told the caller: "{text}"')
        return True

    async def _caller_said(self, text: str) -> None:
        if self.ctx.next_step == "transfer":
            return
        await self._cancel(self._closing)  # They had something to add after the goodbye.
        self.ctx.next_step = None
        await self._cancel(self._turn)
        self.ctx.turn += 1
        self._record("caller", text)
        notes = "".join(f"[Note from the phone system: {note}]\n" for note in self._notes)
        self._notes.clear()
        self.messages.append({"role": "user", "content": notes + text})
        self._turn = asyncio.create_task(self._respond())

    async def _interrupted(self, heard: str) -> None:
        await self._cancel(self._turn)
        self._log.put_nowait(("interrupted", ""))
        self._notes.append(
            f'The caller spoke over your last reply and only heard: "{heard}"'
            if heard
            else "The caller spoke over your last reply before hearing it."
        )

    async def _key_pressed(self, digit: str) -> None:
        language = KEYPAD_LANGUAGES.get(digit)
        if language is None or language not in self.ctx.languages or language == self.ctx.language:
            return
        await self._cancel(self._turn)
        if "error" in await run_tool(self.ctx, "switch_language", {"language": language}):
            return
        await self._announce_language()
        self._notes.append(f"The caller chose {LOCALES[language]} on the keypad. Reply in it.")
        await self._say(self._phrase("switched"))

    # --- One reply ------------------------------------------------------------------------------

    async def _respond(self) -> None:
        try:
            async with asyncio.timeout(get_settings().agent_turn_timeout_seconds):
                await self._run_model()
            self._failures = 0
        except (anthropic.APIError, httpx.HTTPError, TimeoutError, ValueError) as exc:
            # ValueError is a reply or tool arguments that could not be parsed.
            logger.error("Model turn failed on %s: %s", self.ctx.call_id, type(exc).__name__)
            await self._recover()
        except Exception:
            # Whatever went wrong, silence is the worst thing to give a caller.
            logger.exception("Turn crashed on %s", self.ctx.call_id)
            await self._recover()

    async def _recover(self) -> None:
        self._failures += 1
        if self._failures < MAX_FAILURES:
            await self._say(self._phrase("trouble"))
            return
        reason = "The AI receptionist had a technical problem during this call."
        await run_tool(self.ctx, "escalate_to_human", {"reason": reason})
        if self.ctx.next_step == "transfer":
            await self._transfer()
        else:
            text = self._phrase("giving_up")
            await self._say(text)
            self._closing = asyncio.create_task(self._hang_up_after(text))

    async def _run_model(self) -> None:
        said_anything = retried = False
        spoken_last = ""
        for _ in range(MAX_STEPS):
            spoken = held = ""
            blocked = False
            try:
                async with self.llm.stream(
                    system=self.system, messages=self.messages, tools=TOOL_DEFINITIONS
                ) as stream:
                    async for token in stream.text_stream:
                        sentences, held = split_sentences(held + token)
                        for sentence in sentences:
                            blocked = blocked or self._is_false(sentence)
                            if not blocked:
                                spoken += sentence
                                await self._send_text(sentence, last=False)
                    reply = await stream.get_final_message()
                    blocked = blocked or self._is_false(held)
                    if held and not blocked:
                        spoken += held
                        await self._send_text(held, last=False)
            except BaseException:
                # Interrupted or failed part-way: keep what was already sent to the caller.
                if spoken.strip():
                    self.messages.append({"role": "assistant", "content": spoken.strip()})
                    self._record("agent", spoken)
                    self._log.put_nowait(("interrupted", ""))
                raise
            if spoken.strip():
                said_anything = True
                spoken_last = spoken
                self._record("agent", spoken)
                await self._send_text("", last=True)

            calls = [block for block in reply.content if block.type == "tool_use"]
            if blocked and (not calls or any(call.name == "end_call" for call in calls)):
                # Nothing is about to save it, so put the caller right and stay on the line.
                correction = self._phrase("not_saved")
                heard = f"{spoken.strip()} {correction}".strip()
                self.messages.append({"role": "assistant", "content": heard})
                await self._say(correction)
                return

            if reply.stop_reason == "tool_use":
                if not said_anything:
                    await self._say(self._phrase("one_moment"), record=False)
                    said_anything = True
                await self._run_tools(reply.content, calls, unheard=blocked)
                if self.ctx.next_step == "transfer":
                    await self._transfer()
                    return
                if self.ctx.next_step == "hang_up":
                    self._closing = asyncio.create_task(self._hang_up_after(spoken_last))
                    return
                continue

            if not reply.content and not retried:
                # Smaller models sometimes answer with nothing at all. Ask once more.
                logger.warning("Empty reply on %s, asking again", self.ctx.call_id)
                retried = True
                continue

            if reply.stop_reason == "end_turn" and reply.content:
                self.messages.append({"role": "assistant", "content": reply.content})
            elif spoken.strip():
                # Cut short (length limit or refusal). Unfinished blocks must not be replayed.
                logger.warning("Reply stopped early on %s: %s", self.ctx.call_id, reply.stop_reason)
                self.messages.append({"role": "assistant", "content": spoken.strip()})
            if not spoken.strip():
                await self._say(self._phrase("repeat"))
            return
        logger.warning("Too many steps in one turn on %s", self.ctx.call_id)
        await self._say(self._phrase("trouble"))

    async def _run_tools(self, content: list, calls: list, *, unheard: bool) -> None:
        async def work() -> None:
            results = []
            language = self.ctx.language
            for call in calls:  # In order: a later call may depend on an earlier one.
                result = await run_tool(self.ctx, call.name, call.input)
                if unheard:
                    result = result | {"note": UNHEARD}
                results.append(
                    {
                        "type": "tool_result",
                        "tool_use_id": call.id,
                        "content": json.dumps(result, ensure_ascii=False),
                        "is_error": "error" in result,
                    }
                )
            self.messages.append({"role": "assistant", "content": content})
            self.messages.append({"role": "user", "content": results})
            if self.ctx.language != language:
                await self._announce_language()

        task = asyncio.create_task(work())
        try:
            await asyncio.shield(task)
        except asyncio.CancelledError:
            await task
            raise

    # --- Messages to Twilio ---------------------------------------------------------------------

    async def _send_text(self, token: str, *, last: bool, language: str | None = None) -> None:
        locale = LOCALES[language or self.ctx.language]
        await self.send({"type": "text", "token": token, "last": last, "lang": locale})

    async def _say(self, text: str, *, language: str | None = None, record: bool = True) -> None:
        await self._send_text(text, last=True, language=language)
        if record:
            self._record("agent", text)

    async def _announce_language(self) -> None:
        locale = LOCALES[self.ctx.language]
        await self.send(
            {"type": "language", "ttsLanguage": locale, "transcriptionLanguage": locale}
        )

    async def _transfer(self) -> None:
        """Give the call back to Twilio. /voice/session-ended then dials the team."""
        await self.send({"type": "end", "handoffData": json.dumps({"reason": "escalate"})})
        self.ended.set()

    async def _hang_up_after(self, text: str) -> None:
        # Ending the session cuts off speech, so allow time for it to play (about 14 letters a
        # second). If the caller speaks meanwhile, this task is cancelled and the call goes on.
        await asyncio.sleep(min(1.5 + len(text) / 14, 15))
        await self.send({"type": "end"})
        self.ended.set()

    # --- Helpers --------------------------------------------------------------------------------

    def _phrase(self, key: str, language: str | None = None) -> str:
        return PHRASES[language or self.ctx.language][key].format(**self.names)

    def _is_false(self, sentence: str) -> bool:
        false = is_false_claim(sentence, self.ctx.can_claim())
        if false:
            logger.warning("Stopped a false booking claim on %s", self.ctx.call_id)
        return false

    @staticmethod
    async def _cancel(task: asyncio.Task | None) -> None:
        if task and not task.done():
            task.cancel()
            await asyncio.gather(task, return_exceptions=True)

    def _record(self, role: str, text: str) -> None:
        self._log.put_nowait((role, text.strip()))

    async def _write_log(self) -> None:
        """Save the transcript in order, off the reply path so the database never delays speech."""
        last_agent_message = None
        while (entry := await self._log.get()) is not None:
            kind, text = entry
            try:
                async with self.ctx.sessions() as session:
                    if kind == "interrupted":
                        if last_agent_message is None:
                            continue
                        message = await session.get_one(CallMessage, last_agent_message)
                        message.interrupted = True
                    else:
                        message = CallMessage(call_id=self.ctx.call_id, role=kind, text=text)
                        session.add(message)
                    await session.flush()
                    queue_event(
                        session,
                        self.ctx.business_id,
                        "call.message",
                        {
                            "call_id": str(self.ctx.call_id),
                            "id": message.id,
                            "role": message.role,
                            "text": message.text,
                            "interrupted": message.interrupted,
                        },
                    )
                    await session.commit()
                    if kind != "caller":
                        last_agent_message = message.id
            except Exception:
                logger.exception("Could not save a transcript line for %s", self.ctx.call_id)


async def summarize_call(sessions, llm: LanguageModel, call_id) -> None:
    """Write the owner's summary after the call. If it fails, the transcript is still there."""
    try:
        async with sessions() as session:
            call = await session.get_one(
                Call, call_id, options=[selectinload(Call.messages), selectinload(Call.actions)]
            )
            if not any(message.role == "caller" for message in call.messages):
                return
            transcript = "\n".join(f"{m.role}: {m.text}" for m in call.messages)
            actions = "\n".join(
                f"{a.tool} {json.dumps(a.arguments)} -> {json.dumps(a.result)}"
                for a in call.actions
            )
        text = f"<transcript>\n{transcript}\n</transcript>\n<action_log>\n{actions}\n</action_log>"
        summary = await llm.summarize(text)
        if summary is None:
            return
        async with sessions() as session:
            call = await session.get_one(Call, call_id)
            call.summary, call.outcome = summary.summary, summary.outcome
            queue_event(
                session,
                call.business_id,
                "call.updated",
                {"id": str(call.id), "status": call.status},
            )
            await session.commit()
    except Exception:
        logger.exception("Could not summarise call %s", call_id)
