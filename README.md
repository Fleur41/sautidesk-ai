# SautiDesk AI

An AI receptionist for small businesses. It answers the phone in English or Kiswahili, answers
questions from the business's own information, books appointments, and passes a caller to a person
when it should. The team follows calls live and manages bookings on the web or on Android.

## What is here

| Folder | Contents | Status |
| --- | --- | --- |
| [backend/](backend/README.md) | FastAPI service: phone agent, booking rules, API | Ready; not yet tried on a real phone line |
| [frontend/](frontend/README.md) | React web dashboard | All pages work |
| [mobile/](mobile/README.md) | Native Android app | Home, calls, bookings and settings work; push notifications are next |
| [docs/HANDOVER.md](docs/HANDOVER.md) | Put it online and take it over, step by step | Not yet tried on a live server |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | How it fits together, and why | |

## Try it on your computer

1. Start the database: `docker compose up -d postgres`
2. Set up and start the [backend](backend/README.md). The default model is free and runs locally.
3. Start the [web dashboard](frontend/README.md) and sign in.
4. Make a pretend phone call, which needs no phone number. See the backend README.

## Before real customers use it

It needs a Twilio phone number, a public HTTPS address for the backend, and a real test call in each
language. `python -m scripts.check` in `backend/` says what is still missing.
