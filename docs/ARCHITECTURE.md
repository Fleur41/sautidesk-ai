# Architecture

```
Caller ── Twilio ── ConversationRelay ──┐ signed webhooks + WebSocket
                                        ▼
Android app ───┐                  FastAPI backend ─── Language model (replies, tools, summaries)
               ├─ REST + live ──▶   services     ─── PostgreSQL (source of truth)
React web ─────┘   WebSocket
```

| Folder | Contents |
| --- | --- |
| `backend/` | FastAPI service, migrations, tests |
| `frontend/` | React web dashboard (all pages built) |
| `mobile/` | Native Android app |
| `images/` | Design reference |

## Decisions

**ConversationRelay, used directly.** Twilio handles speech in both directions and we exchange text
over a WebSocket. Twilio Agent Connect is built on top of it and aims at multi-channel agents. We
need direct control over interruptions, confirmation and language switching, so it would add a layer
without removing work.

**Kiswahili is a deliberate switch.** Automatic language detection runs on Deepgram and ElevenLabs,
and we found no support for Kiswahili there. Google supports `sw-KE` for listening and speaking, so
the caller presses 2 or asks for it. Twilio's own documentation does not list `sw-KE`, so this needs
a real call to confirm. `KISWAHILI_ENABLED` turns it off.

**The model asks, the backend decides.** Bookings by phone and through the API use the same
`BookingService`. The agent's booking, moving and cancelling tools take two steps: the first returns
the details to read back, and the second works only after the caller has spoken again. The model
cannot skip that step.

**No false confirmations.** Each sentence is checked before it is spoken. If it says something was
booked, moved or cancelled and no tool saved that during the call, the caller hears that it is not
saved yet. This matches wording in English and Kiswahili, so an unusual phrase can still get through.

**No double bookings.** A booking locks the business row until it commits, so two simultaneous
bookings are handled one after the other.

**Tenant isolation.** The business always comes from the signed-in user. Every query goes through
`TenantRepository`, and another business's record answers 404. Twilio numbers are linked by an
administrator and not through the API, so nobody can claim someone else's.

**Sign-in.** Email and password work now. Setting `FIREBASE_PROJECT_ID` also accepts Firebase ID
tokens, checked against Google's public keys, so no service account is stored.

**Two locks on the relay.** The WebSocket needs Twilio's signature and a short-lived token created
for that call.

## Calls

1. `POST /voice/incoming` finds the business, records the call and returns the relay instructions.
2. `WS /voice/relay` runs the conversation (`app/agents/session.py`). Words are sent on as the model
   writes them. If the caller interrupts, the reply stops and the model is told what they heard.
3. `POST /voice/session-ended` transfers to the team if the agent asked, or hangs up.
4. A summary is written in the background. The apps get updates through `WS /api/v1/live`.

If the model service is briefly overloaded, the request is tried twice more within about a second.
If it still fails, the caller hears an apology. After two failures in a row the team is alerted.

## Push notifications

1. After sign-in, the Android app registers with Firebase and sends its installation ID to
   `PUT /api/v1/devices`.
2. When a notification is saved, `app/services/push.py` sends it to every phone of that business.
3. The app shows it, and a tap opens the call or the booking.

Signing out removes the phone. Google also tells the server when the app was uninstalled, and the phone
is then forgotten.

## Known limits

- One backend process. More need shared pub/sub and rate limits, for example Redis.
- One calendar per business, with a `capacity`. Staff do not have their own calendars yet.
- Opening hours cannot cross midnight.
- Callers are recognised by phone number, which can be spoofed. The agent can move or cancel that
  number's bookings, so do not store sensitive data in appointment names.
- Push notifications go through Google and contain the caller's name or number. A locked phone shows
  only the title. If Google stays unavailable for a few seconds, that notification is not sent again.
- Transcripts are kept until the owner deletes the call, or for `TRANSCRIPT_RETENTION_DAYS`. The
  default keeps them, so set a period before real customers use it.

## Design

Android, from `images/SautiDesk_AI_Android_UI_Reference.pdf`: the same dark layout, in the
colours and fonts of the web dashboard. Teal is for main actions, and lime is for live calls and an
agent that is online. Set in `mobile/core/designsystem`. Bottom navigation: Home, Calls, Bookings,
Settings.

Web, from `images/SautiDesk_AI_React_Web_UI_Reference.pdf`: the same pages, with its own look:
midnight teal, white, serif headings and figures, and lime as a small accent. Colours and fonts are
set in `frontend/src/index.css`, and the fonts are served with the site. Pages: Dashboard, Live Calls,
Call History, Appointments, Customers, Agent Settings, Notifications, Analytics.

Left out because Twilio ConversationRelay gives us text and not audio: muting, holding and voice
preview. Instead of listening in, the team reads the live transcript and can type a line for the
agent's voice to say.

| Screen | Endpoints |
| --- | --- |
| Home | `/dashboard`, `/live` |
| Calls | `/calls`, `/calls/{id}` (read, delete), `/calls/{id}/end`, `/calls/{id}/say`, `/live` |
| Bookings | `/appointments`, `/appointments/availability`, `/customers` |
| Customers (web) | `/customers`, `/calls?customer_id=`, `/appointments?customer_id=` |
| Analytics (web) | `/analytics?days=` |
| Notifications | `/notifications`; alert choices are on `/business` |
| Push notifications (Android) | `/devices` |
| Settings | `/agent`, `/business`, `/business/hours`, `/business/faqs`, `/services` |

Android modules so far: `app`; `core` (designsystem, network); `feature` (auth, dashboard,
calls, bookings, customers, notifications, settings). For offline use, `core:network` keeps
the server's last answers (`SavedResponses`) and returns them when it cannot be reached. It is read-only.
Features depend on core and never on each other.

## 20-day checklist

- [x] Day 1-4: backend, booking rules, voice agent, automated tests
- [ ] Day 5: first real phone call in English, then Kiswahili; measure reply speed
- [ ] Day 6: deploy the backend and database, point Twilio at it
- [x] Day 7-9: Android foundation: modules, design system, sign-in, networking
- [x] Day 10-13: Android features: dashboard, calls, bookings, customers, settings, offline cache
- [x] Day 14: push notifications
- [x] Day 15-17: React dashboard
- [ ] Day 18: end-to-end checks on both apps, security review
- [ ] Day 19: Android release build, licence, public README
- [ ] Day 20: demo video and submission
