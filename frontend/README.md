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

Sign in with the account the backend's seed command created, or create a business account.

## Check it

```bash
npm run lint
npm test
npm run build             # also checks the types; the site is written to dist/
```

## Deploy

Set `VITE_API_URL` before building, then host `dist/` as a static site. Send unknown paths to
`index.html`, and add the site's address to the backend's `CORS_ORIGINS`.

## How it is organised

| Folder | Contents |
| --- | --- |
| `src/lib` | API client and token refresh, live updates, formatting |
| `src/components` | Layout and shared components |
| `src/features` | One folder per area: auth, dashboard, calls, notifications |

Live updates arrive over one WebSocket. Each event refreshes the data it affects, so pages do not
poll. The session is kept in the browser's local storage, so never render untrusted HTML.
