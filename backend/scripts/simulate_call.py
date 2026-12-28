"""Talk to the agent by typing, without Twilio. The server must be running with a model key set.

    python -m scripts.simulate_call --to +14155550100

It plays Twilio's part of the protocol, so everything except speech is the real thing. Type what
the caller says, "/1" or "/2" to press a key, and Ctrl-D to hang up. This uses paid model tokens.
"""

import argparse
import asyncio
import json
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid
import xml.etree.ElementTree as ET

import websockets
from twilio.request_validator import RequestValidator

from app.core.config import get_settings


def sign(url: str, params: dict) -> dict[str, str]:
    token = get_settings().twilio_auth_token.get_secret_value()
    return {"X-Twilio-Signature": RequestValidator(token).compute_signature(url, params)}


def start_call(server: str, form: dict) -> ET.Element:
    request = urllib.request.Request(
        f"{server}/voice/incoming",
        data=urllib.parse.urlencode(form).encode(),
        headers=sign(get_settings().public_base_url + "/voice/incoming", form),
    )
    try:
        with urllib.request.urlopen(request) as response:
            return ET.fromstring(response.read())
    except urllib.error.HTTPError as exc:
        sys.exit(f"The server answered {exc.code}: {exc.read().decode()}")


async def listen(ws) -> None:
    async for raw in ws:
        message = json.loads(raw)
        if message["type"] == "text":
            print(message["token"], end="\n" if message["last"] else "", flush=True)
        else:
            print(f"[{raw}]")
    print("[the agent ended the call]")


async def talk(ws) -> None:
    while line := await asyncio.to_thread(sys.stdin.readline):
        text = line.strip()
        if text.startswith("/") and len(text) == 2:
            await ws.send(json.dumps({"type": "dtmf", "digit": text[1]}))
        elif text:
            await ws.send(json.dumps({"type": "prompt", "voicePrompt": text, "last": True}))


async def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--server", default="http://localhost:8000")
    parser.add_argument("--to", required=True, help="the business's Twilio number")
    parser.add_argument("--caller", default="+254712345678")
    args = parser.parse_args()

    form = {"CallSid": f"SIM{uuid.uuid4().hex}", "From": args.caller, "To": args.to}
    twiml = await asyncio.to_thread(start_call, args.server, form)
    relay = twiml.find("Connect/ConversationRelay")
    if relay is None:
        sys.exit("No agent answered: " + ET.tostring(twiml, encoding="unicode"))
    token = relay.find("Parameter").get("value")
    async with websockets.connect(
        args.server.replace("http", "ws", 1) + "/voice/relay",
        additional_headers=sign(relay.get("url"), {}),
    ) as ws:
        await ws.send(json.dumps({"type": "setup", "customParameters": {"token": token}}))
        tasks = [asyncio.create_task(listen(ws)), asyncio.create_task(talk(ws))]
        await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
        for task in tasks:
            task.cancel()


if __name__ == "__main__":
    asyncio.run(main())
