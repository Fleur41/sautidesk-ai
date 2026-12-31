# SautiDesk AI

**More than answering calls. Getting things done.**

SautiDesk AI is a phone receptionist for small businesses, built on
[Twilio ConversationRelay](https://www.twilio.com/docs/voice/conversationrelay). Customers call a normal
phone number and talk to it in English or Kiswahili. It answers questions from the business's own
information, books appointments, and passes the caller to a person when it should. The team follows
calls live and manages bookings on the web or on Android.

**Try the web dashboard:** <https://sautidesk-bh4n.onrender.com>. It runs on a free server that sleeps
when nobody visits, so the first page can take about a minute.

**Phone number:** not connected yet. It will be added here.

![The web dashboard, showing that the agent is online, a live call and the day's numbers](images/screenshots/web-dashboard.png)

**Contents:** [Screenshots](#screenshots) · [Architecture](#architecture) · [What it does](#what-it-does) ·
[What it is built with](#what-it-is-built-with) · [Run it](#run-it-on-your-computer) · [Contributor](#contributor)

## Screenshots

All of them show a made-up clinic with sample customers and calls.

### Web dashboard

| Follow a call as it happens |
| --- |
| ![A live call with its transcript, and a box to type a line for the agent to say](images/screenshots/web-live-call.png) |

| Appointments | Analytics |
| --- | --- |
| ![A month calendar beside the upcoming appointments](images/screenshots/web-appointments.png) | ![Calls, bookings and trends for the last 30 days](images/screenshots/web-analytics.png) |

### Android app

| Home | Live call | Bookings | Notifications |
| --- | --- | --- | --- |
| ![The agent's status and the day's numbers](images/screenshots/app-home.png) | ![A live call with its latest lines](images/screenshots/app-calls.png) | ![Upcoming appointments by day](images/screenshots/app-bookings.png) | ![Reminders, new bookings and missed calls](images/screenshots/app-notifications.png) |

## Architecture

One backend serves the phone agent, the web dashboard and the Android app, so a booking made on a call
appears in both.

```mermaid
flowchart LR
    caller([Caller])

    subgraph twilio [Twilio]
        number[Phone number]
        relay["ConversationRelay<br/>speech to text, text to speech"]
    end

    subgraph backend [FastAPI backend]
        voice["Voice agent<br/>conversation, interruptions"]
        tools["Checked tools<br/>book, move, cancel, hand over"]
        services["Business rules<br/>bookings, customers, analytics"]
        api["REST API<br/>and live updates"]
    end

    subgraph clients [For the team]
        web["Web dashboard<br/>React"]
        android["Android app<br/>Kotlin, Compose"]
    end

    llm["Language model<br/>Gemini"]
    db[("PostgreSQL")]

    caller <-->|speech| number
    number <--> relay
    relay <-->|"text over WebSocket"| voice
    voice <-->|"replies, tool calls"| llm
    voice --> tools
    tools --> services
    services <--> db
    api --> services
    web <-->|"HTTPS, WebSocket"| api
    android <-->|"HTTPS, WebSocket"| api
```

### What happens when someone books by phone

```mermaid
sequenceDiagram
    actor C as Caller
    participant T as Twilio
    participant B as Backend
    participant M as Language model
    participant D as PostgreSQL
    participant A as Web and Android

    C->>T: Calls the number
    T->>B: Signed webhook
    B-->>T: Start ConversationRelay
    C->>T: "A consultation tomorrow at 10, please"
    T->>B: What the caller said, as text
    B->>M: Conversation and available tools
    M-->>B: Asks to book
    B->>D: Is that time free?
    B-->>C: Reads the details back and asks
    C->>B: "Yes, that is right"
    B->>M: Conversation so far
    M-->>B: Asks to book again
    B->>D: Saves the booking
    B-->>C: "Your consultation is booked"
    B-->>A: Shows the booking and transcript live
```

The model can only ask. The backend checks the time, requires the caller to speak again before it saves,
and stops the agent from saying something is booked when it is not. The reasons behind these choices are
in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## What it does

**On the phone**

- Answers questions about services, prices, opening hours and anything the business has written down
- Checks free times, and books, moves or cancels appointments after the caller confirms
- Speaks English and Kiswahili, and handles being interrupted
- Passes the caller to a person, or leaves the team an urgent message
- Writes a short summary after the call

**For the team**

- Live transcripts, with the option to type a line for the agent to say or to end the call
- Call history, bookings, customers, analytics and alerts
- An Android app with push notifications for new bookings, missed calls and callers who need a person,
  which also shows its last copy of each screen without a connection
- Settings for the agent's greeting, voice, languages, knowledge, services and hours

## What it is built with

| Part | Technology |
| --- | --- |
| Voice | Twilio Voice and ConversationRelay |
| Language model | Gemini by default online; any OpenAI-style service, Claude or a free local model also works |
| Backend | Python, FastAPI, SQLAlchemy, Alembic, PostgreSQL |
| Web | React, TypeScript, Vite, Tailwind CSS, TanStack Query |
| Android | Kotlin, Jetpack Compose, Coroutines, Firebase Cloud Messaging |
| Hosting | Render and Neon |

## Where things are

| Folder | Contents | Status |
| --- | --- | --- |
| [backend/](backend/README.md) | Phone agent, booking rules, API | Online; tested with simulated calls, not yet on a real phone line |
| [frontend/](frontend/README.md) | Web dashboard | Online; all pages work |
| [mobile/](mobile/README.md) | Native Android app | All screens and push notifications work; tested on an emulator |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Decisions and known limits | |
| [docs/HANDOVER.md](docs/HANDOVER.md) | Put it online, step by step | Followed for the online version |

## Run it on your computer

You need Docker, Python 3.11 or newer, and Node.js 22.12 or newer.

1. Start the database: `docker compose up -d postgres`
2. Set up and start the [backend](backend/README.md). The default model is free and runs locally.
3. Start the [web dashboard](frontend/README.md) and sign in.
4. Make a pretend phone call, which needs no phone number:

   ```bash
   cd backend
   python -m scripts.simulate_call --to +14155550100
   ```

To use a real phone number, see
[Connect a real phone number](backend/README.md#connect-a-real-phone-number). In `backend/`,
`python -m scripts.check` says what is still missing.

## Test it

```bash
(cd backend && pytest)
(cd frontend && npm test)
(cd mobile && ./gradlew :core:network:test)
```

## Contributor

Designed and built by [Fleur41](https://github.com/Fleur41).

## Licence

[MIT](LICENSE)
