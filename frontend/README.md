# SautiDesk web dashboard

React, TypeScript, Vite and Tailwind CSS. It uses the same backend as the Android app.

## Run it

Needs Node.js 22.12 or newer and the [backend](../backend/README.md) running.

```bash
cd frontend
npm install
cp .env.example .env      # set VITE_API_URL to the backend's address
npm run dev               # http://localhost:5173
```

**Forgot your password?** needs an email service; see the backend README.

Sign in with the account the backend's seed command created, or create a business account.

## What works

| Page | What you can do |
| --- | --- |
| Search box | Find customers and calls from any page |
| Dashboard | See today's calls and bookings, what callers are saying right now, whether the agent is online, and what is still worth setting up; click a number to open the calls or bookings behind it |
| Live Calls | Follow the transcript, see who is calling and what the agent did, type a line for the agent to say, end the call |
| Call History | Search, filter, read transcripts; the owner can delete a call |
| Appointments | Browse by month, or as a list grouped by day; book, move, confirm, complete or cancel |
| Customers | Search, add and edit; see each customer's calls and appointments |
| Analytics | See trends for 7, 30 or 90 days, answered and missed calls, top services and how calls ended |
| Agent Settings | Change the agent, business details, services, FAQs, opening hours, languages and alerts |
| Notifications | Read alerts and open the call or appointment they are about |

On phones and small tablets, a bar at the bottom opens Home, Calls, Bookings and Settings. The menu button at
the top opens every page. Home adds quick actions, Appointments keeps the calendar behind **Pick a day**, and
Agent Settings opens one setting at a time.

Only the owner can change Agent Settings. Changes apply from the next call. The phone number is linked
from the backend, see its README.

Appointment times are always shown in the business's timezone, not the reader's. The backend decides
which times are free, so the web app, the Android app and the phone agent follow the same rules.

## Check it

```bash
npm run lint
npm test
npm run build             # also checks the types; the site is written to dist/
```

## Deploy

The repository's `Dockerfile` builds this site and lets the backend serve it, so there is nothing to set.
See [docs/HANDOVER.md](../docs/HANDOVER.md).

To host it separately, set `VITE_API_URL` before building, then host `dist/` as a static site. Send unknown paths to
`index.html`, and add the site's address to the backend's `CORS_ORIGINS`.

## How it is organised

| Folder | Contents |
| --- | --- |
| `src/lib` | API client and token refresh, live updates, formatting |
| `src/components` | Layout and shared components |
| `src/features` | One folder per area: auth, dashboard, calls, appointments, customers, analytics, settings, notifications, search |

Live updates arrive over one WebSocket. Each event refreshes the data it affects, so pages do not
poll. The session is kept in the browser's local storage, so never render untrusted HTML.
