# SautiDesk AI backend

One FastAPI service for the phone agent, the web dashboard and the Android app. The design and its
reasons are in [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md).

## Run it

Needs Python 3.11 or newer and PostgreSQL (`docker compose up -d postgres` from the repository root).

```bash
cd backend
python3.11 -m venv .venv && source .venv/bin/activate
pip install -r requirements-dev.txt
cp .env.example .env            # then fill it in
alembic upgrade head
DEMO_PASSWORD='choose-one' TWILIO_PHONE_NUMBER=+14155550100 python -m scripts.seed
uvicorn app.main:app --reload
```

API documentation: http://localhost:8000/docs

## Choose a model

The default is free, runs on your own computer and needs no key. Install [Ollama](https://ollama.com)
and, with it running:

```bash
ollama pull qwen3:8b                  # about 5 GB
ollama create sautidesk -f Modelfile
```

Any service with an OpenAI-style API also works. Set these in `.env` and restart the server:

| Service | `LLM_BASE_URL` | Key from |
| --- | --- | --- |
| Gemini | `https://generativelanguage.googleapis.com/v1beta/openai` | https://aistudio.google.com/apikey |
| Groq | `https://api.groq.com/openai/v1` | https://console.groq.com/keys |

Put the key in `LLM_API_KEY` and a model with tool calling in `LLM_MODEL`. If it answers 400, leave
`LLM_REASONING_EFFORT` empty. Free allowances are small and each reply uses one or more requests.
A deployed server cannot reach Ollama on your computer, so it needs one of these.

`LLM_PROVIDER=anthropic` with `ANTHROPIC_API_KEY` uses Claude, which is paid.

In Docker, `localhost` is the container itself. For Ollama use
`LLM_BASE_URL=http://host.docker.internal:11434/v1`.

## Check your setup

```bash
python -m scripts.check
```

It tries the database, the model, Twilio and the public address with your real settings, and says
what to fix. It sends one short request to the model.

## Test it

```bash
pytest          # starts its own embedded PostgreSQL, no Docker needed
ruff check .
```

The tests cover full phone calls over real HTTP and WebSocket connections. Twilio and the language
model are stand-ins, so they do not cover speech quality, reply speed or how well the model behaves.

## Talk to the agent without a phone

With the server and the model running:

```bash
python -m scripts.simulate_call --to +14155550100
```

`TWILIO_AUTH_TOKEN` can be any made-up value for this, but it must not be empty.

## Connect a real phone number

1. In the Twilio Console, under Voice > Settings > Privacy & Security, accept the AI/ML addendum.
   ConversationRelay does not work without it.
2. Start a tunnel: `cloudflared tunnel --url http://localhost:8000`. Put its https address in
   `PUBLIC_BASE_URL` and restart the server.
3. On your Twilio number, set both to HTTP POST:
   - A call comes in: `<PUBLIC_BASE_URL>/voice/incoming`
   - Call status changes: `<PUBLIC_BASE_URL>/voice/status`
4. Run the seed command again with your number in `TWILIO_PHONE_NUMBER`, then call it. Add
   `OWNER_EMAIL` to link the number to another business than the demo clinic.

| What happens | Likely cause |
| --- | --- |
| "This number is not in service" | The number was not linked. Run the seed command with it. |
| 403 in the server log | `PUBLIC_BASE_URL` or `TWILIO_AUTH_TOKEN` does not match Twilio. |
| The call drops as it connects | Read the Twilio Console error log. Try `KISWAHILI_ENABLED=false`. |
| "Refused a relay connection" in the log | The WebSocket signature did not match. Check `PUBLIC_BASE_URL`. |
| "I'm having trouble right now" | The model request failed, after two more tries if the service was overloaded. The server log has the error type. |

## Password reset

With `BREVO_API_KEY` and `EMAIL_FROM` set, **Forgot your password?** emails a link that works once, for
30 minutes. Brevo is free for 300 emails a day. Without it, make a link yourself and send it privately:

```bash
python -m scripts.reset_link owner@example.com
```

In development, links open the first address in `CORS_ORIGINS`.

## Push notifications

With `FIREBASE_SERVICE_ACCOUNT` set, missed calls, callers who need a person, bookings and reminders are
also sent to the Android phones signed in to the business. The alert choices in Agent Settings apply
here too. Step 9 of [docs/HANDOVER.md](../docs/HANDOVER.md) shows where the key comes from.

## Deploy

[docs/HANDOVER.md](../docs/HANDOVER.md) puts everything online for free, step by step. For another
host, build the `Dockerfile` in the repository root. The image serves the web dashboard too, applies
migrations on start and listens on `$PORT`.

- Set `ENVIRONMENT=production`. The server then refuses to start with a weak `JWT_SECRET`, without
  https, with signature checks turned off, or without a usable model.
- Set `TRANSCRIPT_RETENTION_DAYS` before real customers call.
- Run **one** instance. Live updates and rate limits are held in memory.
- Set `CLIENT_IP_HEADER` to the header in which your host puts the visitor's address. Otherwise all
  users share one sign-in limit. Only name a header that your host always overwrites.
- With `DEMO_PASSWORD` or `TWILIO_PHONE_NUMBER` set, the seed command runs on every start.
