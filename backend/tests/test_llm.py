"""The real Anthropic client against a local stand-in for the API: what we send, what we parse."""

import json

import pytest
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse, StreamingResponse

from app.agents.llm import ClaudeModel
from app.agents.tools import TOOL_DEFINITIONS


def sse(*events: dict) -> str:
    return "".join(f"event: {e['type']}\ndata: {json.dumps(e)}\n\n" for e in events)


MESSAGE = {
    "id": "msg_1",
    "type": "message",
    "role": "assistant",
    "model": "claude-opus-5-6",
    "content": [],
    "stop_reason": None,
    "stop_sequence": None,
    "usage": {"input_tokens": 10, "output_tokens": 1},
}


def block(index: int, start: dict, *deltas: dict) -> list[dict]:
    return [
        {"type": "content_block_start", "index": index, "content_block": start},
        *({"type": "content_block_delta", "index": index, "delta": d} for d in deltas),
        {"type": "content_block_stop", "index": index},
    ]


TOOL_TURN = sse(
    {"type": "message_start", "message": MESSAGE},
    *block(
        0,
        {"type": "thinking", "thinking": "", "signature": ""},
        {"type": "signature_delta", "signature": "sig"},
    ),
    *block(1, {"type": "text", "text": ""}, {"type": "text_delta", "text": "Goodbye."}),
    *block(
        2,
        {"type": "tool_use", "id": "t1", "name": "end_call", "input": {}},
        {"type": "input_json_delta", "partial_json": "{}"},
    ),
    {
        "type": "message_delta",
        "delta": {"stop_reason": "tool_use", "stop_sequence": None},
        "usage": {"output_tokens": 9},
    },
    {"type": "message_stop"},
)


@pytest.fixture
async def api(monkeypatch):
    import asyncio

    import uvicorn

    fake, seen = FastAPI(), []

    @fake.post("/v1/messages")
    async def messages(request: Request):
        body = await request.json()
        seen.append((body, request.headers))
        if body.get("stream"):
            return StreamingResponse(iter([TOOL_TURN]), media_type="text/event-stream")
        text = json.dumps({"summary": "Booked.", "outcome": "booked"})
        return JSONResponse(
            {**MESSAGE, "content": [{"type": "text", "text": text}], "stop_reason": "end_turn"}
        )

    server = uvicorn.Server(uvicorn.Config(fake, port=0, log_level="warning"))
    task = asyncio.create_task(server.serve())
    while not server.started:
        await asyncio.sleep(0.01)
    port = server.servers[0].sockets[0].getsockname()[1]
    monkeypatch.setenv("ANTHROPIC_BASE_URL", f"http://127.0.0.1:{port}")
    yield seen
    server.should_exit = True
    await task


async def test_stream_and_replay(api):
    model = ClaudeModel()
    system = [{"type": "text", "text": "You answer phones."}]
    messages: list = [{"role": "user", "content": "Bye"}]
    for _ in range(2):  # The second request replays the first reply, thinking block included.
        async with model.stream(system=system, messages=messages, tools=TOOL_DEFINITIONS) as stream:
            spoken = [token async for token in stream.text_stream]
            reply = await stream.get_final_message()
        assert spoken == ["Goodbye."]
        assert reply.stop_reason == "tool_use"
        messages += [
            {"role": "assistant", "content": reply.content},
            {
                "role": "user",
                "content": [{"type": "tool_result", "tool_use_id": "t1", "content": "{}"}],
            },
        ]
    body, headers = api[1]
    assert body["model"] == "claude-opus-5-6"
    assert body["output_config"] == {"effort": "low"}
    assert body["fallbacks"] == "default"
    assert "server-side-fallback" in headers["anthropic-beta"]
    assert [b["type"] for b in body["messages"][1]["content"]] == ["thinking", "text", "tool_use"]
    assert body["messages"][1]["content"][0]["signature"] == "sig"


async def test_summary(api):
    result = await ClaudeModel().summarize("caller: hello")
    assert result is not None and result.outcome == "booked"


def test_every_tool_schema_is_strict():
    for tool in TOOL_DEFINITIONS:
        schema = tool["input_schema"]
        assert tool["strict"] and schema["additionalProperties"] is False
        assert set(schema.get("required", [])) == set(schema["properties"])
