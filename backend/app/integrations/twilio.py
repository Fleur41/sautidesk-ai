import asyncio
import json
from functools import lru_cache
from typing import Any

from fastapi import Request, WebSocket
from twilio.base.exceptions import TwilioException
from twilio.request_validator import RequestValidator
from twilio.rest import Client
from twilio.twiml.voice_response import Connect, VoiceResponse

from app.core.config import get_settings
from app.core.errors import ForbiddenError, UnavailableError

LOCALES = {"en": "en-US", "sw": "sw-KE"}

# Twilio's documented default voice for each speech provider.
ENGLISH_VOICES = {
    "default": {"tts_provider": "ElevenLabs"},
    "aoede": {"tts_provider": "Google", "voice": "en-US-Chirp3-HD-Aoede"},
    "joanna": {"tts_provider": "Amazon", "voice": "Joanna-Neural"},
}


def _signed_by_twilio(url: str, params: dict[str, Any], signature: str) -> bool:
    token = get_settings().twilio_auth_token.get_secret_value()
    return bool(token and signature) and RequestValidator(token).validate(url, params, signature)


async def verified_form(request: Request) -> dict[str, str]:
    """FastAPI dependency: the webhook's form fields, once the signature checks out."""
    settings = get_settings()
    params = {key: str(value) for key, value in (await request.form()).items()}
    if settings.twilio_validate_signatures:
        # Behind a proxy request.url is the internal address, but Twilio signed the public one.
        url = settings.public_base_url + request.url.path
        if request.url.query:
            url += "?" + request.url.query
        if not _signed_by_twilio(url, params, request.headers.get("X-Twilio-Signature", "")):
            raise ForbiddenError("Invalid Twilio signature.", code="invalid_signature")
    return params


def relay_signature_ok(ws: WebSocket) -> bool:
    """Check the WebSocket handshake.

    Twilio documents the header, but not whether the signed URL is written wss:// or https://.
    Either proves the sender holds our auth token, so both are accepted.
    """
    settings = get_settings()
    if not settings.twilio_validate_signatures:
        return True
    signature = ws.headers.get("x-twilio-signature", "")
    return any(
        _signed_by_twilio(base + ws.url.path + slash, {}, signature)
        for base in (settings.websocket_base_url, settings.public_base_url)
        for slash in ("", "/")
    )


def relay_twiml(
    *, token: str, language: str, languages: tuple[str, ...], voice: str, hints: list[str]
) -> str:
    settings = get_settings()
    response = VoiceResponse()
    connect = Connect(action=f"{settings.public_base_url}/voice/session-ended", method="POST")
    relay = connect.conversation_relay(
        url=f"{settings.websocket_base_url}/voice/relay",
        language=LOCALES[language],
        interruptible="any",
        dtmf_detection=True,
        ignore_backchannel=True,
        hints=",".join(hint.replace(",", " ") for hint in hints),
    )
    relay.language(code=LOCALES["en"], transcription_provider="Deepgram", **ENGLISH_VOICES[voice])
    if "sw" in languages:
        # Of the providers ConversationRelay offers, Google documents sw-KE for both directions.
        relay.language(
            code=LOCALES["sw"],
            tts_provider="Google",
            voice=settings.kiswahili_voice,
            transcription_provider="Google",
            speech_model=settings.kiswahili_speech_model,
        )
    relay.parameter(name="token", value=token)
    response.append(connect)
    return str(response)


def say_twiml(message: str = "", *, dial: str | None = None) -> str:
    response = VoiceResponse()
    if message:
        response.say(message)
    if dial:
        response.dial(dial)
    else:
        response.hangup()
    return str(response)


def parse_handoff(value: str | None) -> dict:
    try:
        data = json.loads(value or "{}")
    except ValueError:
        return {}
    return data if isinstance(data, dict) else {}


@lru_cache
def _client() -> Client:
    settings = get_settings()
    return Client(settings.twilio_account_sid, settings.twilio_auth_token.get_secret_value())


async def hang_up(call_sid: str) -> None:
    settings = get_settings()
    if not (settings.twilio_account_sid and settings.twilio_auth_token.get_secret_value()):
        raise UnavailableError("Twilio is not configured.")
    try:
        await asyncio.to_thread(lambda: _client().calls(call_sid).update(status="completed"))
    except TwilioException as exc:
        raise UnavailableError("Twilio could not end the call.") from exc
