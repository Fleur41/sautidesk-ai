"""The OpenAI-style client against canned HTTP: what we send, what we parse."""

import json

import httpx
import pytest

from app.agents import chat_model
from app.agents.chat_model import ChatModel
from app.agents.tools import TOOL_DEFINITIONS, BookAppointment

SYSTEM = [{"type": "text", "text": "You answer"}, {"type": "text", "text": "phones."}]


def sse(*choices: dict) -> str:
    lines = [f"data: {json.dumps({'choices': [choice]})}\n\n" for choice in choices]
    return "".join(lines) + "data: [DONE]\n\n"


def call(index: int, **function) -> dict:
    return {"delta": {"tool_calls": [{"index": index, "function": function}]}}


def fake(body: str | dict, status: int = 200) -> tuple[ChatModel, list[dict]]:
    seen: list[dict] = []

    def answer(request: httpx.Request) -> httpx.Response:
        seen.append(json.loads(request.content))
        text = body if isinstance(body, str) else json.dumps(body)
        return httpx.Response(status, text=text)

    model = ChatModel()
    model.client = httpx.AsyncClient(
        base_url="http://model/v1/", transport=httpx.MockTransport(answer)
    )
    return model, seen


async def ask(model: ChatModel, messages: list):
    async with model.stream(system=SYSTEM, messages=messages, tools=TOOL_DEFINITIONS) as stream:
        spoken = [token async for token in stream.text_stream]
        return spoken, await stream.get_final_message()


async def test_tool_call_in_pieces_and_replay():
    first = call(0, name="check_availability", arguments='{"service": "Mas')
    first["delta"]["tool_calls"][0] |= {"id": "c1", "extra_content": {"google": "signature"}}
    model, seen = fake(
        sse(
            {"delta": {"content": "Let me "}},
            {"delta": {"content": "check."}},
            first,
            call(0, arguments='sage", "day": "2027-01-04"}'),
            call(1, name="end_call"),
            {"delta": {}, "finish_reason": "tool_calls"},
        )
    )
    messages: list = [{"role": "user", "content": "Any massage slots?"}]
    spoken, reply = await ask(model, messages)
    assert spoken == ["Let me ", "check."]
    assert reply.stop_reason == "tool_use"
    _, check, end = reply.content
    assert check.input == {"service": "Massage", "day": "2027-01-04"}
    assert end.input == {} and end.id

    results = [{"type": "tool_result", "tool_use_id": "c1", "content": "{}", "is_error": False}]
    messages += [
        {"role": "assistant", "content": reply.content},
        {"role": "user", "content": results},
    ]
    await ask(model, messages)
    system, user, assistant, tool = seen[1]["messages"]
    assert system == {"role": "system", "content": "You answer\n\nphones."}
    assert user["content"] == "Any massage slots?"
    assert assistant["content"] == "Let me check."
    assert assistant["tool_calls"][0]["extra_content"] == {"google": "signature"}
    assert tool == {"role": "tool", "tool_call_id": "c1", "content": "{}"}
    assert len(seen[1]["tools"]) == len(TOOL_DEFINITIONS)


async def test_plain_reply_and_length_limit():
    model, _ = fake(sse({"delta": {"content": "Hello."}, "finish_reason": "stop"}))
    _, reply = await ask(model, [{"role": "user", "content": "Hi"}])
    assert reply.stop_reason == "end_turn"
    unfinished = call(0, name="end_call", arguments='{"a')
    model, _ = fake(sse(unfinished, {"delta": {}, "finish_reason": "length"}))
    _, reply = await ask(model, [{"role": "user", "content": "Hi"}])
    assert reply.stop_reason == "length" and reply.content == []


async def test_failures_are_ones_the_call_recovers_from():
    hello = [{"role": "user", "content": "Hi"}]
    with pytest.raises(httpx.HTTPError):
        await ask(fake("quota used up", 429)[0], hello)
    for broken in (
        sse({"delta": {"content": "Hel"}}),
        'data: {"error": {"message": "overloaded"}}\n\n',
        sse(call(0, name="end_call", arguments="{"), {"delta": {}, "finish_reason": "stop"}),
    ):
        with pytest.raises(ValueError):
            await ask(fake(broken)[0], hello)


HELLO = [{"role": "user", "content": "Hi"}]
GREETING = sse({"delta": {"content": "Hello."}, "finish_reason": "stop"})


def flaky(monkeypatch, *answers: tuple[int, str] | Exception) -> tuple[ChatModel, list[str]]:
    """A service that gives these answers in turn. Any request beyond them fails the test."""
    monkeypatch.setattr(chat_model, "RETRY_DELAYS", (0, 0))
    left, seen = list(answers), []

    def answer(request: httpx.Request) -> httpx.Response:
        seen.append(request.content.decode())
        result = left.pop(0)
        if isinstance(result, Exception):
            raise result
        return httpx.Response(result[0], text=result[1])

    model = ChatModel()
    model.client = httpx.AsyncClient(
        base_url="http://model/v1/", transport=httpx.MockTransport(answer)
    )
    return model, seen


@pytest.mark.parametrize("failure", [(503, "high demand"), httpx.ConnectError("refused")])
async def test_brief_failure_is_retried(monkeypatch, failure):
    model, seen = flaky(monkeypatch, failure, failure, (200, GREETING))
    spoken, reply = await ask(model, HELLO)
    assert spoken == ["Hello."] and reply.stop_reason == "end_turn"
    assert len(seen) == 3 and len(set(seen)) == 1


@pytest.mark.parametrize("failure", [(503, "high demand"), httpx.ConnectError("refused")])
async def test_lasting_failure_gives_up(monkeypatch, failure):
    model, seen = flaky(monkeypatch, failure, failure, failure)
    with pytest.raises(httpx.HTTPError):
        await ask(model, HELLO)
    assert len(seen) == 3


@pytest.mark.parametrize("status", [400, 401, 404, 429])
async def test_failures_that_will_not_pass_are_not_retried(monkeypatch, status):
    model, seen = flaky(monkeypatch, (status, "no"))
    with pytest.raises(httpx.HTTPStatusError):
        await ask(model, HELLO)
    assert len(seen) == 1


async def test_reply_that_breaks_off_is_not_retried(monkeypatch):
    model, seen = flaky(monkeypatch, (200, sse({"delta": {"content": "Hel"}})))
    with pytest.raises(ValueError):
        await ask(model, HELLO)
    assert len(seen) == 1


async def test_summary_is_retried(monkeypatch):
    text = json.dumps({"summary": "Booked.", "outcome": "booked"})
    body = {"choices": [{"message": {"content": text}, "finish_reason": "stop"}]}
    model, seen = flaky(monkeypatch, (503, "high demand"), (200, json.dumps(body)))
    result = await model.summarize("caller: hello")
    assert result is not None and result.summary == "Booked."
    assert len(seen) == 2


async def test_summary():
    text = json.dumps({"summary": "Booked.", "outcome": "booked"})
    model, _ = fake({"choices": [{"message": {"content": text}, "finish_reason": "stop"}]})
    result = await model.summarize("caller: hello")
    assert result is not None and result.outcome == "booked"


@pytest.mark.parametrize(
    "sent, kept",
    [
        (None, None),
        ("null", None),
        ("", None),
        ("<caller's phone number>", None),
        ("0712 345 678", "0712 345 678"),
        ("12", "12"),  # Wrong, but the caller gave it: the booking rules reject it and say why.
    ],
)
def test_placeholder_text_is_not_a_phone_number(sent, kept):
    args = {"service": "Massage", "starts_at": "2027-01-04T10:00", "customer_name": "Alex"}
    assert BookAppointment.model_validate(args | {"phone": sent}).phone == kept
