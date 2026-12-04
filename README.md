# TRSProject — Live Call Transcription Platform

TRSProject is an Android and backend platform that provides real-time live call transcription. An Android client streams microphone audio over WebSockets to a Kotlin/Ktor backend server hosted on Render, which integrates with Twilio for phone numbers, voice calls, and speech handling, and relays live transcripts back to the client in real time.

---

## 🛠️ Programming Languages Used & Component Breakdown

### 1. Languages Used
- **Kotlin**: The primary programming language used for both the Android client application and the backend server.
- **Gradle Kotlin DSL (`.gradle.kts`)**: Used for build configuration, project dependency management, and build logic across both modules.
- **Dockerfile / YAML**: Used for containerization (`Dockerfile`, `docker-compose.yml`) ensuring parity between local development and cloud production environments.

### 2. Parts Written in Which Languages
- **Android Client (`/android`)**: Written entirely in **Kotlin**, leveraging modern Android APIs (`AudioRecord`, Coroutines, WebSockets, Jetpack Compose/Views).
- **Backend Server (`/server`)**: Written entirely in **Kotlin**, using the **Ktor** framework for asynchronous server-side routing and WebSockets, along with Twilio and Supabase client libraries.
- **Infrastructure & Build Scripts**: Configured via **Gradle Kotlin DSL**, **Dockerfiles**, and **Docker Compose**.

---

## 🏗️ Major Modules & Component Relationships

The project is structured as a monorepo containing two main decoupled components and several supporting cloud services:

```
┌─────────────────────────┐          WebSocket          ┌──────────────────────────┐
│                         │  (Raw Audio / Transcripts)  │                          │
│     Android Client      │ ◄─────────────────────────► │     Ktor Backend Server  │
│      (/android)         │                             │     (Hosted on Render)   │
└─────────────────────────>                             └────────────┬─────────────┘
                                                                     │
                                                   Voice / Webhooks  │ TwiML Gather / Media
                                                                     ▼
                                                        ┌──────────────────────────┐
                                                        │          Twilio          │
                                                        │  (Phone Numbers & Voice) │
                                                        └──────────────────────────┘
                                                                     │
                                                        ┌──────────────────────────┐
                                                        │         Supabase         │
                                                        │  (Auth & Data Storage)   │
                                                        └──────────────────────────┘
```

1. **Frontend: Android Client (`/android`)**
   - **Role**: Captures microphone audio from the device, maintains a WebSocket connection with the backend server on Render, and renders real-time transcription updates on screen.
2. **Backend: Ktor Server (`/server`)**
   - **Role**: Hosted on Render, acts as the central API and WebSocket gateway. Handles Twilio voice callbacks, TwiML generation, speech recognition results, and broadcasts transcripts back to connected clients. Also integrates with Supabase for authentication and persistence.
3. **Cloud Hosting & External Services**
   - **Render**: Hosts the deployed Ktor backend server via automatic push-to-deploy Docker containers from the `main` branch.
   - **Twilio**: Provides phone numbers, outbound/inbound calling, and speech processing / TwiML gathering.
   - **Supabase**: Handles user authentication and persistent storage of call/transcript records.

---

## 🚀 Local Installation & Setup Guide

The Ktor backend server is already deployed and running on Render in production. Therefore, team members only need to set up the Android client locally and point it to the production Render backend.

### Prerequisites
- **Android Studio** (current stable version) with Android SDK and Emulator (API 26+) or a physical Android device.
- **Git**.

### 1. Clone the Repository
```bash
git clone <repo-url> TRSProject
cd TRSProject
```

### 2. Open and Run the Android Client
1. Open Android Studio and choose **Open**, selecting the **`/android`** folder (not the repo root directly).
2. Wait for Gradle sync to complete.
3. Verify that the network configuration points to the deployed Render server URL (`wss://...` or `https://...`).
4. Run the app on an emulator or physical device, grant microphone permissions, and start calling/streaming!

*(Note: Running the backend server locally via `./gradlew run` or Docker is only required if you are actively developing backend features in `/server`).*

---

## 📱 User Sign-Up & Phone Number Configuration

### 1. Signing Up in the App
1. Launch the app on your emulator or physical Android device.
2. On the **Auth Screen**, toggle or tap to switch to **"Create Account"**.
3. Enter your **Full Name**, **Email**, and **Password**, then tap **Sign Up**.
4. Once authenticated via Supabase, you will be taken to the main dashboard.

### 2. Adding a Phone Number (Testing)
1. Navigate to your **Personal Info / Account Settings** screen within the app.
2. Enter your personal phone number and your TRS Relay (Twilio) phone number.
3. For testing purposes, you can use the test phone number:
   - **`+12182745801`**
4. Save your changes to complete your profile setup and start making/receiving transcribed calls.

---

For detailed step-by-step instructions, troubleshooting, and architecture notes, please refer to **[SETUP.md](./SETUP.md)**.

