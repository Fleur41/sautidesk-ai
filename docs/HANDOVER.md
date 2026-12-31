# Taking over SautiDesk AI

For the person who will own and run this project. It puts the backend and the web dashboard online as
one free service, connects a phone number, and builds the Android app. Allow about an hour. You need
a web browser, and Android Studio for the app.

Create every account below **in your own name**. Do not reuse the previous owner's keys.

## What it costs

| Service | For | Cost |
| --- | --- | --- |
| [GitHub](https://github.com) | The code | Free |
| [Neon](https://neon.com) | The database | Free up to 1 GB |
| [Google AI Studio](https://aistudio.google.com/apikey) | The language model | Free with daily limits |
| [Render](https://render.com) | The server and web dashboard | Free, but it falls asleep; see below |
| [Twilio](https://www.twilio.com) | The phone number and calls | Trial credit, then paid per month and per minute |
| [Firebase](https://console.firebase.google.com) | Notifications on Android phones; optional | Free |
| [Brevo](https://www.brevo.com) | Password reset emails; optional | Free up to 300 emails a day |

Limits and prices change, so check them before you rely on them.

**The free server falls asleep after 15 minutes without visitors and needs about a minute to wake.**
Twilio does not wait that long, so the first caller hears an error. Before a demonstration, open the
website and wait until it appears. For real customers, choose a paid Render plan, which stays awake.

**The free model has a daily limit**, and each reply on a call uses one or more requests. When it runs
out, the agent says it is having trouble. Before real customers call, also read Google's terms on how
it may use what is sent on the free plan, because calls contain personal details.

## 1. Get the code

Fork the repository on GitHub, or accept the transfer from the previous owner.

## 2. Create the database

1. On Neon, create a project. Choose the region **AWS US East (N. Virginia)**, near the server.
2. Press **Connect** and copy the address that starts with `postgresql://`. It contains a password, so
   press **Show password** first if you see `****` in it.

## 3. Get a model key

In Google AI Studio, create an API key and copy it.

## 4. Get a phone number

You can skip this and add it later. Everything except real calls works without it.

1. On Twilio, buy a number that can receive voice calls. Any country works.
2. Under Voice > Settings > Privacy & Security, accept the AI/ML addendum. Calls fail without it.
3. Copy the Account SID and the Auth Token from the Console's home page.

## 5. Set up password reset emails

You can skip this too. Without it, you make reset links yourself; see "If someone forgets their password".

1. On Brevo, add and confirm the address the emails should come from, under **Senders**.
2. Create an API key and copy it.

An address at Gmail or another free provider may land in spam. Your own domain, confirmed at Brevo, is
more reliable.

## 6. Put it online

1. On Render, choose **New > Blueprint** and connect your copy of the repository. Render reads
   [render.yaml](../render.yaml).
2. Fill in what it asks for:

   | Name | Value |
   | --- | --- |
   | `LLM_API_KEY` | The key from step 3 |
   | `DATABASE_URL` | The address from step 2. It contains `neon.tech`, never `localhost` |
   | `FIREBASE_SERVICE_ACCOUNT` | Leave empty for now; see step 9 |
   | `BREVO_API_KEY`, `EMAIL_FROM` | The key and the confirmed address from step 5, or leave empty |
   | `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN` | From step 4, or leave empty |
   | `TWILIO_PHONE_NUMBER` | Your number with its `+` code, or leave empty |
   | `DEMO_PASSWORD` | At least 8 characters to create a demo clinic, or leave empty |
   | `OWNER_EMAIL` | Leave empty for now |

   Leave **Blueprint Path** empty.
3. Submit the form once. Submitting it again makes a second copy of the service.
4. The first build takes several minutes. Then open the address Render shows at the top of the service.
   Render may add letters to the name, as in `https://sautidesk-ab12.onrender.com`. You should see the
   sign-in page.

If the deploy fails, open it under **Deploys** and read the last lines of the log. Correct the value
under **Environment**, then choose **Save, rebuild, and deploy**.

| The log says | What to correct |
| --- | --- |
| `LLM_API_KEY is not set to a real key` | `LLM_API_KEY` is empty or is not a key |
| `Connect call failed ('127.0.0.1', 5432)` | `DATABASE_URL` is empty or points to `localhost`. Use the address from Neon |

For the demo clinic, sign in as `demo@sautidesk.example` with your `DEMO_PASSWORD`. For your own
business, choose **Create a business account**.

## 7. Connect the phone number

1. In Twilio, open your number and set both of these to **HTTP POST**:
   - A call comes in: `https://YOUR-ADDRESS/voice/incoming`
   - Call status changes: `https://YOUR-ADDRESS/voice/status`
2. With `TWILIO_PHONE_NUMBER` set and `OWNER_EMAIL` empty, calls reach the demo clinic. To send them to
   your own business, set `OWNER_EMAIL` to the email you signed up with, under **Environment** in
   Render. Save, and the server restarts and links the number.
3. Under **Logs**, look for "Calls to … now reach …". A line with `SETUP:` means it did not work, and
   the line above says why.
4. Call the number. Try English first, then press 2 for Kiswahili.

If a call fails, see the table in [backend/README.md](../backend/README.md#connect-a-real-phone-number).

## 8. Build the Android app

1. Make a signing key once. Android Studio includes `keytool`. It asks you to choose a password:

   ```bash
   cd mobile
   keytool -genkeypair -keystore sautidesk.jks -alias sautidesk -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Create the file `mobile/keystore.properties`. Git ignores it and the key:

   ```properties
   storeFile=sautidesk.jks
   storePassword=your-password
   keyAlias=sautidesk
   keyPassword=your-password
   ```

3. Build the app with your own address:

   ```bash
   ./gradlew :app:assembleRelease -Psautidesk.releaseApiUrl=https://YOUR-ADDRESS
   ```

4. Copy `app/build/outputs/apk/release/app-release.apk` to a phone and open it.

**Back up the key and its password somewhere safe.** Without them you cannot update an installed app.

## 9. Turn on push notifications

You can skip this. Without it, the app gets updates only while it is open.

1. In the Firebase console, create a project. Google Analytics is not needed.
2. Add an Android app with the package name `com.sautidesk.app`. Download `google-services.json` into
   `mobile/app/` and build the app again. Git leaves this file out, so keep a copy.
3. Under **Project settings > Service accounts**, press **Generate new private key**. This file lets
   anyone send notifications as you: never share it or put it in the repository.
4. In Render, under **Environment**, paste the whole text of that file as `FIREBASE_SERVICE_ACCOUNT` and
   save. Then delete the file from your computer.
5. Sign in on the phone and allow notifications.

Both files must come from the same Firebase project.

## If someone forgets their password

With step 5 done, they choose **Forgot your password?** on the sign-in page of the website or the app.

Without it, you make the link. First be sure who is asking, because the link gives access to the account:

1. In Render, under **Environment**, add `RESET_PASSWORD_FOR` with their email address and save.
2. When the server has restarted, copy the link from **Logs** and send it to them privately. It works
   once, for 30 minutes.
3. Remove `RESET_PASSWORD_FOR` again. Otherwise every restart writes a new link to the log.

Changing a password signs out every device.

## Before real customers call

- [ ] Make a test call in each language, and one that asks for a person.
- [ ] Replace the demo details with your own in Agent Settings, including the team's phone number.
- [ ] Move to a paid Render plan, and to a paid model plan if calls run into the limit.
- [ ] Decide how long to keep what callers said: `TRANSCRIPT_RETENTION_DAYS` is 30 here.
- [ ] Tell callers what you record, as the law where you are requires.

## What is not finished

- It has not been tried on a real phone line, only with simulated calls. Speech quality, reply speed and
  the Kiswahili voice are untested.
- Password emails have not been tried with a real Brevo account.
- Offline, the Android app can only show what was opened before.
- Only one copy of the server may run, because live updates are kept in its memory.

## For the previous owner

- [ ] Transfer the repository or let the new owner fork it.
- [ ] Delete your own Twilio and model keys once they are no longer used.
- [ ] Never send `.env` files, signing keys or passwords along with the code.
