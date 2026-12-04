# TRSProject — Team Setup Guide (Live Call Transcription & Twilio Integration)

This guide gets all team members from a fresh clone to a working environment. The backend Ktor server is already hosted and running live on **Render**, so developers only need to set up the Android client locally and point it to the production backend.

## 1. Architecture

```
Android client --(WebSocket, audio/call events)--> Render-Hosted Ktor Server
Ktor server    --(TwiML / Media Streams)--------> Twilio
Twilio         --(Speech Callbacks / Partial)--> Ktor Server
Ktor Server    --(WebSocket, transcript messages)---> Android client
```

Supabase sits alongside the Ktor server for auth and persisting call logs/transcript records.

## 2. Repo layout

```
/android        Android Studio project (Kotlin)
/server         Ktor backend (Gradle Kotlin DSL)
SETUP.md        This file
README.md       Project overview
.gitignore      Shared ignore rules (Android + Gradle/Ktor + secrets)
docker-compose.yml   Local-dev container for the server (optional, for backend devs)
```

This is a monorepo — one `git clone` gets both client and server. Open the `/android` directory directly in Android Studio.

## 3. Prerequisites (install once, per member)

| Tool | Notes |
|---|---|
| **Android Studio** (current stable) | Install an SDK platform + at least one emulator image (API 26+), or use a physical device with USB debugging enabled. |
| **Git** | Standard clone/branch/PR workflow. |

## 4. Clone and branch

```bash
git clone <repo-url> TRSProject
cd TRSProject
git checkout -b <yourname>/<short-task-description>
```

Open a PR into `main` when ready for review; don't push directly to `main`.

## 5. Android client setup

1. Open Android Studio → **Open** → select the `/android` folder (not the
   repo root).
2. Let Gradle sync finish on first open.
3. `minSdk 26` / target the latest stable SDK.
4. Manifest permissions needed:
   - `android.permission.RECORD_AUDIO`
   - `android.permission.INTERNET`
5. Pointing the client at the backend:
   - By default, release and debug builds point to the **Render** production server (`wss://...`).

## 6. Sign-Up & Phone Number Configuration

1. **Sign Up**: Launch the app, select **"Create Account"**, enter your name, email, and password, and tap **Sign Up**.
2. **Phone Number**: Go to **Personal Info / Account Settings** and enter your phone number and TRS Relay number. For testing, you can use:
   - **`+12182745801`**

## 7. Backend (Render & Optional Local Development)

- **Production Backend**: The Ktor server is deployed and live on Render, automatically updated on merges to `main`. No manual server setup is required for standard client/frontend development.
- **Backend Contributors Only**: If you are modifying server code in `/server`, you can run it locally using Docker Compose or Gradle:
  ```bash
  docker compose up --build
  ```
  *(Requires `.env` with Twilio and Supabase keys from the team vault).*

## 8. End-to-end smoke test

1. Run the Android client on an emulator or physical device.
2. Sign up, configure your test number (`+12182745801`), grant microphone permissions, and verify live transcription during calls.

