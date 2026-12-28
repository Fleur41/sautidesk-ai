"""Phone calls from end to end. The server, webhooks, signatures, WebSocket and database are real.
Only Twilio (played by the test) and the language model (scripted) are stand-ins."""

import asyncio
import json
import xml.etree.ElementTree as ET
from contextlib import asynccontextmanager
from types import SimpleNamespace

import httpx
import pytest
import uvicorn
import websockets
from sqlalchemy import select
from twilio.request_validator import RequestValidator

from app.agents import session as session_module
from app.agents.llm import CallSummary
from app.core.config import get_settings
from app.database.session import SessionFactory
from app.main import app
from app.models import Appointment, Customer
from app.services.events import bus
from tests.conftest import CALLER, TWILIO_NUMBER, next_monday, set_agent

PUBLIC = "https://voice.test"


def say(text: str, pause: float = 0):
    """A plain reply. `pause` leaves the stream hanging after the first word."""
    return SimpleNamespace(text=text, tools=[], pause=pause)


def use(tool: str, text: str = "", **arguments):
    return SimpleNamespace(text=text, tools=[(tool, arguments)], pause=0)


class ScriptedModel:
    def __init__(self, *replies):
        self.replies = list(replies)
        self.requests: list[list] = []

    @asynccontextmanager
    async def stream(self, *, system, messages, tools):
        self.requests.append(list(messages))
        reply = self.replies.pop(0)
        if isinstance(reply, Exception):
            raise reply

        async def words():
            for index, word in enumerate(reply.text.split(" ")):
                if index == 1 and reply.pause:
                    await asyncio.sleep(reply.pause)
                if word:
                    yield word if index == 0 else f" {word}"

        content = [SimpleNamespace(type="text", text=reply.text)] if reply.text else []
        content += [
            SimpleNamespace(type="tool_use", id=f"tool_{len(self.requests)}", name=n, input=a)
            for n, a in reply.tools
        ]

        async def final():
            return SimpleNamespace(
                content=content, stop_reason="tool_use" if reply.tools else "end_turn"
            )

        yield SimpleNamespace(text_stream=words(), get_final_message=final)

    async def summarize(self, transcript: str) -> CallSummary:
        return CallSummary(summary="The caller booked a consultation.", outcome="booked")

    def tool_results(self) -> list[dict]:
        """The results the model saw most recently."""
        return [json.loads(r["content"]) for r in self.requests[-1][-1]["content"]]


@pytest.fixture
async def server():
    config = uvicorn.Config(app, port=0, log_level="warning", lifespan="off")
    instance = uvicorn.Server(config)
    task = asyncio.create_task(instance.serve())
    while not instance.started:
        await asyncio.sleep(0.01)
    yield f"127.0.0.1:{instance.servers[0].sockets[0].getsockname()[1]}"
    instance.should_exit = True
    await task


def sign(url: str, params: dict) -> str:
    return RequestValidator("test-auth-token").compute_signature(url, params)


async def webhook(server: str, path: str, **params) -> httpx.Response:
    async with httpx.AsyncClient() as client:
        return await client.post(
            f"http://{server}{path}",
            data=params,
            headers={"X-Twilio-Signature": sign(PUBLIC + path, params)},
        )


async def dial(server: str, sid: str = "CA1", caller: str = CALLER) -> ET.Element:
    response = await webhook(server, "/voice/incoming", CallSid=sid, From=caller, To=TWILIO_NUMBER)
    assert response.status_code == 200, response.text
    return ET.fromstring(response.text)


class Phone:
    """The Twilio end of the relay."""

    def __init__(self, ws):
        self.ws = ws

    async def receive(self) -> dict:
        return json.loads(await asyncio.wait_for(self.ws.recv(), 5))

    async def hear(self) -> str:
        """Listen until the agent finishes one stretch of speech."""
        heard = ""
        while True:
            message = await self.receive()
            assert message["type"] == "text", message
            heard += message["token"]
            if message["last"]:
                return heard

    async def speak(self, text: str) -> None:
        await self.ws.send(json.dumps({"type": "prompt", "voicePrompt": text, "last": True}))

    async def send(self, **event) -> None:
        await self.ws.send(json.dumps(event))


@asynccontextmanager
async def call(server: str, *, url: str = "wss://voice.test/voice/relay", **options):
    twiml = await dial(server, **options)
    relay = twiml.find("Connect/ConversationRelay")
    token = relay.find("Parameter").get("value")
    async with websockets.connect(
        f"ws://{server}/voice/relay", additional_headers={"X-Twilio-Signature": sign(url, {})}
    ) as ws:
        await ws.send(json.dumps({"type": "setup", "customParameters": {"token": token}}))
        phone = Phone(ws)
        assert "thank you for calling" in await phone.hear()
        assert "bonyeza mbili" in await phone.hear()
        yield phone


async def wait_until(check, seconds: float = 5):
    async with asyncio.timeout(seconds):
        while not (result := await check()):
            await asyncio.sleep(0.02)
        return result


async def finished_call(owner) -> dict:
    async def check():
        items = (await owner.get("/calls")).json()["items"]
        return items and items[0]["ended_at"] and items[0]["summary"] and items[0]

    summary = await wait_until(check)
    return (await owner.get(f"/calls/{summary['id']}")).json()


async def test_caller_books_and_the_apps_see_it(server, owner, clinic):
    start = f"{next_monday(10):%Y-%m-%dT%H:%M}"
    details = {
        "service": "consultation",
        "starts_at": start,
        "customer_name": "Amina",
        "phone": None,
    }
    app.state.llm = model = ScriptedModel(
        use("check_availability", service="Consultation", day=start[:10]),
        say("Ten o'clock is free. What is your name?"),
        use("book_appointment", **details),
        say("A consultation on Monday at ten for Amina. Is that right?"),
        use("book_appointment", **details),
        say("You are booked."),
    )
    with bus.subscribe(clinic["business"].id) as events:
        async with call(server) as phone:
            live = (await owner.get("/dashboard")).json()["live_calls"]
            assert [c["from_number"] for c in live] == [CALLER]

            await phone.speak("I need a consultation on Monday")
            assert await phone.hear() == "One moment, please."
            assert await phone.hear() == "Ten o'clock is free. What is your name?"
            assert "10:00" in model.tool_results()[0]["free_start_times"]

            await phone.speak("Amina, ten is fine")
            await phone.hear()
            assert "Is that right?" in await phone.hear()
            assert model.tool_results()[0]["status"] == "confirmation_required"
            assert (await owner.get("/appointments")).json()["total"] == 0

            await phone.speak("Yes")
            await phone.hear()
            assert await phone.hear() == "You are booked."
            assert model.tool_results()[0]["status"] == "done"

    record = await finished_call(owner)
    appointment = (await owner.get("/appointments")).json()["items"][0]
    assert appointment["source"] == "agent"
    assert appointment["customer"]["name"] == "Amina"
    assert appointment["customer"]["phone"] == CALLER
    assert appointment["call_id"] == record["id"]
    assert record["status"] == "completed"
    assert record["outcome"] == "booked"
    assert [a["tool"] for a in record["actions"]] == ["check_availability", "book_appointment"]
    assert [m["role"] for m in record["messages"]][-2:] == ["caller", "agent"]
    seen = set()
    while not events.empty():
        seen.add(events.get_nowait()["type"])
    assert {"call.updated", "call.message", "appointment.updated", "notification.created"} <= seen


async def test_agent_cannot_book_without_a_caller_reply(server, owner, clinic):
    """Two identical calls in one turn, or a changed detail after the yes, must not book."""
    ten = {
        "service": "Consultation",
        "starts_at": f"{next_monday(10):%Y-%m-%dT%H:%M}",
        "customer_name": "Amina",
        "phone": None,
    }
    eleven = {**ten, "starts_at": f"{next_monday(11):%Y-%m-%dT%H:%M}"}
    app.state.llm = model = ScriptedModel(
        use("book_appointment", **ten),
        use("book_appointment", **ten),
        say("Ten, is that right?"),
        use("book_appointment", **eleven),
        say("Eleven, is that right?"),
    )
    async with call(server) as phone:
        await phone.speak("Book me in")
        await phone.hear()
        await phone.hear()
        assert model.tool_results()[0]["status"] == "confirmation_required"
        await phone.speak("Yes")
        await phone.hear()
        await phone.hear()
        assert model.tool_results()[0]["status"] == "confirmation_required"
    assert (await owner.get("/appointments")).json()["total"] == 0


async def test_false_confirmation_is_never_spoken(server, owner, clinic):
    details = {
        "service": "Consultation",
        "starts_at": f"{next_monday(10):%Y-%m-%dT%H:%M}",
        "customer_name": "Amina",
        "phone": None,
    }
    app.state.llm = model = ScriptedModel(
        say("Great. Your consultation is booked for Monday."),
        use("book_appointment", **details),
        say("Your consultation is confirmed for Monday, please confirm."),
        use("end_call", "You are booked. Goodbye."),
        use("book_appointment", "You are booked.", **details),
        say("You are booked."),
    )
    async with call(server) as phone:
        await phone.speak("Book me in on Monday at ten")
        assert await phone.hear() == "Great."
        assert "not been saved yet" in await phone.hear()
        await phone.speak("Yes")
        assert await phone.hear() == "One moment, please."
        assert "not been saved yet" in await phone.hear()
        await phone.speak("Thanks, bye")
        assert "not been saved yet" in await phone.hear()  # And the call stays open.
        assert (await owner.get("/appointments")).json()["total"] == 0
        await phone.speak("Yes, go ahead")
        assert await phone.hear() == "One moment, please."
        assert await phone.hear() == "You are booked."
        result = model.tool_results()[0]
        assert result["status"] == "done" and "did not hear" in result["note"]
    assert (await owner.get("/appointments")).json()["total"] == 1


async def test_an_empty_reply_is_asked_for_again(server, owner, clinic):
    app.state.llm = model = ScriptedModel(say(""), say("We open at eight."), say(""), say(""))
    async with call(server) as phone:
        await phone.speak("When do you open?")
        assert await phone.hear() == "We open at eight."
        assert model.requests[0] == model.requests[1]
        await phone.speak("And on Sunday?")
        assert "didn't catch that" in await phone.hear()  # Only one more try per turn.


async def test_caller_only_reaches_their_own_appointments(server, owner, clinic):
    other = await owner.post(
        "/appointments",
        json={
            "customer_id": str(clinic["customer"].id),
            "service_id": str(clinic["service"].id),
            "starts_at": next_monday(9).isoformat(),
        },
    )
    app.state.llm = model = ScriptedModel(
        use("find_my_appointments"),
        use("cancel_appointment", appointment_id=other.json()["id"]),
        say("I cannot find that one."),
    )
    async with call(server) as phone:
        await phone.speak("Cancel Grace's appointment")
        await phone.hear()
        await phone.hear()
        assert json.loads(model.requests[1][-1]["content"][0]["content"]) == {"upcoming": []}
        assert model.tool_results()[0]["error"] == "not_found"
    current = await owner.get(f"/appointments/{other.json()['id']}")
    assert current.json()["status"] == "confirmed"


async def test_interruption_is_kept_in_order(server, owner, clinic):
    app.state.llm = model = ScriptedModel(
        say("Yes. We are open eight to six", pause=30), say("Two thousand shillings.")
    )
    async with call(server) as phone:
        await phone.speak("When are you open?")
        assert (await phone.receive())["token"] == "Yes."
        await phone.send(type="interrupt", utteranceUntilInterrupt="Yes.")
        await phone.speak("Actually, how much is it?")
        assert await phone.hear() == "Two thousand shillings."
    first, partial, second = model.requests[1]
    assert first["role"] == "user"
    assert partial == {"role": "assistant", "content": "Yes."}
    assert 'only heard: "Yes."' in second["content"]
    assert second["content"].endswith("Actually, how much is it?")
    record = await finished_call(owner)
    assert [m["text"] for m in record["messages"] if m["interrupted"]] == ["Yes."]


async def test_switching_to_kiswahili_by_tool_and_keypad(server, owner, clinic):
    app.state.llm = ScriptedModel(use("switch_language", language="sw"), say("Karibu sana."))
    async with call(server) as phone:
        await phone.speak("Kiswahili tafadhali")
        await phone.hear()
        assert await phone.receive() == {
            "type": "language",
            "ttsLanguage": "sw-KE",
            "transcriptionLanguage": "sw-KE",
        }
        reply = await phone.receive()
        assert reply["lang"] == "sw-KE"
        await phone.hear()
        await phone.send(type="dtmf", digit="1")
        assert (await phone.receive())["ttsLanguage"] == "en-US"
        assert "English" in await phone.hear()
    record = await finished_call(owner)
    assert record["language"] == "en"
    async with SessionFactory() as session:
        customer = await session.scalar(select(Customer).where(Customer.phone == CALLER))
        assert customer.language == "en"


async def test_escalation_transfers_to_the_team(server, owner, clinic):
    await set_agent(clinic["business"].id, escalation_phone="+254711000000")
    app.state.llm = ScriptedModel(use("escalate_to_human", reason="Wants to discuss a bill"))
    async with call(server) as phone:
        await phone.speak("Let me talk to a person")
        await phone.hear()
        end = await phone.receive()
        assert end["type"] == "end"
    response = await webhook(
        server,
        "/voice/session-ended",
        CallSid="CA1",
        SessionStatus="ended",
        HandoffData=end["handoffData"],
    )
    assert ET.fromstring(response.text).find("Dial").text == "+254711000000"
    record = await finished_call(owner)
    assert record["status"] == "escalated"
    assert record["escalation_reason"] == "Wants to discuss a bill"
    kinds = [n["type"] for n in (await owner.get("/notifications")).json()["items"]]
    assert "escalation" in kinds


async def test_model_failures_never_leave_silence(server, owner, clinic, monkeypatch):
    monkeypatch.setattr(session_module.asyncio, "sleep", _fast_sleep(asyncio.sleep))
    app.state.llm = ScriptedModel(ValueError("bad json"), ValueError("bad json"))
    async with call(server) as phone:
        await phone.speak("Hello?")
        assert "having trouble" in await phone.hear()
        await phone.speak("Hello?")
        assert "call you back" in await phone.hear()
        assert (await phone.receive()) == {"type": "end"}

    async def escalated():
        items = (await owner.get("/calls")).json()["items"]
        return items[0]["ended_at"] and items[0]["status"] == "escalated"

    assert await wait_until(escalated)


def _fast_sleep(real):
    async def sleep(seconds, *args):
        await real(min(seconds, 0.02), *args)

    return sleep


async def test_forged_requests_are_refused(server, clinic):
    form = {"CallSid": "CA9", "From": CALLER, "To": TWILIO_NUMBER}
    async with httpx.AsyncClient() as client:
        for headers in ({}, {"X-Twilio-Signature": "forged"}):
            response = await client.post(
                f"http://{server}/voice/incoming", data=form, headers=headers
            )
            assert response.status_code == 403
    with pytest.raises(websockets.InvalidStatus):
        await websockets.connect(f"ws://{server}/voice/relay")


async def test_relay_accepts_an_https_signature_but_needs_its_token(server, clinic):
    app.state.llm = ScriptedModel()
    async with call(server, url="https://voice.test/voice/relay"):
        pass
    headers = {"X-Twilio-Signature": sign("wss://voice.test/voice/relay", {})}
    async with websockets.connect(f"ws://{server}/voice/relay", additional_headers=headers) as ws:
        await ws.send(json.dumps({"type": "setup", "customParameters": {"token": "nope"}}))
        with pytest.raises(websockets.ConnectionClosed):
            await ws.recv()


async def test_twiml_declares_both_languages(server, clinic, monkeypatch):
    relay = (await dial(server)).find("Connect/ConversationRelay")
    assert relay.get("url") == "wss://voice.test/voice/relay"
    assert [x.get("code") for x in relay.findall("Language")] == ["en-US", "sw-KE"]
    monkeypatch.setattr(get_settings(), "kiswahili_enabled", False)
    relay = (await dial(server, sid="CA2")).find("Connect/ConversationRelay")
    assert [x.get("code") for x in relay.findall("Language")] == ["en-US"]


async def test_agent_switched_off(server, owner, clinic):
    await set_agent(clinic["business"].id, enabled=False)
    twiml = await dial(server)
    assert twiml.find("Hangup") is not None
    assert (await owner.get("/calls")).json()["items"][0]["status"] == "missed"
    assert (await owner.get("/notifications")).json()["items"][0]["type"] == "missed_call"


async def test_retried_webhook_and_lost_relay(server, owner, clinic):
    await dial(server)
    await dial(server)
    await webhook(server, "/voice/status", CallSid="CA1", CallStatus="completed")
    await webhook(server, "/voice/status", CallSid="CA1", CallStatus="completed")
    page = (await owner.get("/calls")).json()
    assert page["total"] == 1
    assert page["items"][0]["status"] == "missed"
    assert (await owner.get("/notifications")).json()["total"] == 1


async def test_hidden_number_must_give_a_phone(server, owner, clinic):
    details = {
        "service": "Consultation",
        "starts_at": f"{next_monday(10):%Y-%m-%dT%H:%M}",
        "customer_name": "Amina",
    }
    app.state.llm = model = ScriptedModel(
        use("book_appointment", **details, phone=None),
        say("What is your number?"),
        use("book_appointment", **details, phone="0722 000 111"),
        say("Is that right?"),
        use("book_appointment", **details, phone="0722 000 111"),
        say("Booked."),
    )
    async with call(server, caller="anonymous") as phone:
        for text in ("Book me", "0722 000 111", "Yes"):
            await phone.speak(text)
            await phone.hear()
            await phone.hear()
        assert model.tool_results()[0]["status"] == "done"
    async with SessionFactory() as session:
        appointment = await session.scalar(select(Appointment))
        assert appointment.customer.phone == "+254722000111"


async def test_live_socket_streams_events(server, owner, clinic):
    async with websockets.connect(f"ws://{server}/api/v1/live") as ws:
        await ws.send(json.dumps({"token": owner.headers["Authorization"].split()[1]}))
        assert json.loads(await ws.recv())["type"] == "ready"
        await dial(server)
        assert json.loads(await asyncio.wait_for(ws.recv(), 5))["type"] == "call.updated"
    async with websockets.connect(f"ws://{server}/api/v1/live") as ws:
        await ws.send(json.dumps({"token": "nope"}))
        with pytest.raises(websockets.ConnectionClosed) as closed:
            await ws.recv()
        assert closed.value.rcvd.code == 4401


async def test_signing_out_ends_an_open_live_socket(server, owner, monkeypatch):
    monkeypatch.setattr("app.api.v1.live.CHECK_SESSION_SECONDS", 0.05)
    async with websockets.connect(f"ws://{server}/api/v1/live") as ws:
        await ws.send(json.dumps({"token": owner.headers["Authorization"].split()[1]}))
        assert json.loads(await ws.recv())["type"] == "ready"
        with pytest.raises(TimeoutError):  # It stays open while the session is good.
            await asyncio.wait_for(ws.recv(), 0.3)
        assert (await owner.post("/auth/logout")).status_code == 204
        with pytest.raises(websockets.ConnectionClosed) as closed:
            await asyncio.wait_for(ws.recv(), 5)
        assert closed.value.rcvd.code == 4401


async def test_the_team_can_speak_on_a_live_call(server, owner, stranger, clinic):
    app.state.llm = model = ScriptedModel(
        say("Yes. Let me think about that", pause=30), say("Anything else?")
    )
    async with call(server) as phone:
        call_id = (await owner.get("/dashboard")).json()["live_calls"][0]["id"]
        line = {"text": "This is Sam. We can fit you in today."}
        assert (await stranger.post(f"/calls/{call_id}/say", json=line)).status_code == 404
        await phone.speak("Is there really nothing today?")
        assert (await phone.receive())["token"] == "Yes."
        assert (await owner.post(f"/calls/{call_id}/say", json=line)).status_code == 204
        assert await phone.hear() == line["text"]
        await phone.speak("Great")
        assert await phone.hear() == "Anything else?"
        assert "team member" in model.requests[-1][-1]["content"]
    record = await finished_call(owner)
    assert [m["text"] for m in record["messages"] if m["role"] == "staff"] == [line["text"]]
    assert (await owner.post(f"/calls/{call_id}/say", json=line)).status_code == 409


async def test_a_business_can_answer_in_english_only(server, owner, clinic):
    await set_agent(clinic["business"].id, kiswahili_enabled=False)
    relay = (await dial(server)).find("Connect/ConversationRelay")
    assert [x.get("code") for x in relay.findall("Language")] == ["en-US"]


async def test_missed_call_alerts_can_be_turned_off(server, owner, clinic):
    await owner.patch("/business", json={"notify_calls": False})
    await dial(server)
    await webhook(server, "/voice/status", CallSid="CA1", CallStatus="completed")
    assert (await owner.get("/calls")).json()["items"][0]["status"] == "missed"
    assert (await owner.get("/notifications")).json()["total"] == 0
