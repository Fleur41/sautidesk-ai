# SautiDesk for Android

Kotlin and Jetpack Compose. Needs the Android SDK (platform 37.1) and JDK 17 or newer. Android Studio
includes both.

## Run it

1. Start the backend on port 8010 (see [backend/README.md](../backend/README.md)):
   `uvicorn app.main:app --port 8010`
2. Connect a phone or start an emulator, then let it reach this computer:
   `adb reverse tcp:8010 tcp:8010`
3. `./gradlew :app:installDebug`

Sign in with the demo account the backend's seed command created, or create a business account.

## What works

| Screen | What you can do |
| --- | --- |
| Home | See today's calls and bookings, whether the agent is online, and what is being said on live calls; tap a number to open the calls or bookings behind it; jump to a new booking, the calls, the customers or the settings |
| Calls | See the latest lines of each live call and end it from the list; open one to read the whole transcript or type a line for the agent to say; search and read past calls; the owner can delete one |
| Bookings | See upcoming, past and cancelled appointments; book, move, confirm, complete or cancel |
| Customers | Opened from Home, a call or a booking. Search and sort everyone who has called or booked; add or edit a customer; see their appointments and calls, phone or email them, and book for them |
| Notifications | Opened from the bell on Home, which counts the unread ones. Read past alerts, open the call or booking they are about, or mark them all as read |
| Settings | Switch the agent on or off; change its languages, voice, greeting, opening hours, knowledge, services, questions, alerts and the team's number. Only the owner can change these |

Business details such as the name and timezone are changed in the web app.

Without a connection, the app shows its last copy of the screens you have opened, with a line at the top
that says how old it is. Changes, searches and free booking times need a connection. The copies are kept
in the app's private storage for at most 7 days, and signing out erases them.

Missed calls, callers who need a person, bookings and reminders arrive as notifications, also when the
app is closed. Tapping one opens the call or the booking. A locked phone hides the name and number. This
needs `app/google-services.json` from your Firebase project, and the matching key on the server: see step
9 of [docs/HANDOVER.md](../docs/HANDOVER.md). Without the file the app builds and works, but gets updates
only while it is open.

The look follows `images/SautiDesk_AI_Android_UI_Reference.pdf` in the colours and lettering of the web
dashboard. Both fonts are bundled under the SIL Open Font License; the licences are in
`core/designsystem/src/main/assets/licenses`.

Times are shown in the business's timezone, not the phone's.

## Test and build

Set `ANDROID_HOME` to your Android SDK first, for example `export ANDROID_HOME=~/Library/Android/sdk`
on a Mac.

```bash
./gradlew :core:network:test :app:lintDebug
./gradlew :app:assembleRelease -Psautidesk.releaseApiUrl=https://your-server
```

The release APK is unsigned without a `keystore.properties` file. See step 8 of
[docs/HANDOVER.md](../docs/HANDOVER.md).

## Modules

| Module | Contents |
| --- | --- |
| `app` | Start-up, the saved session, notifications, and how the screens connect |
| `core:designsystem` | Colours, fonts and shared components |
| `core:network` | The API client, token refresh, live events and saved answers. Plain Kotlin, no Android |
| `feature:auth` | Sign in and create an account |
| `feature:dashboard` | Home |
| `feature:calls` | Call list, live call and transcript |
| `feature:bookings` | Appointment list, details and booking form |
| `feature:customers` | Customer list, profile and form |
| `feature:notifications` | Past alerts |
| `feature:settings` | The agent, opening hours, knowledge and alerts |
