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

## Test and build

```bash
./gradlew :core:network:test :app:lintDebug
./gradlew :app:assembleRelease -Psautidesk.releaseApiUrl=https://your-server
```

The release APK is unsigned until signing is set up.

## Modules

| Module | Contents |
| --- | --- |
| `app` | Start-up, the saved session, choosing between sign-in and Home |
| `core:designsystem` | Colours, type and shared components |
| `core:network` | The API client and token refresh. Plain Kotlin, no Android |
| `feature:auth` | Sign in and create an account |
| `feature:dashboard` | Home |
