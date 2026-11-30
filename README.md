<div align="center">

# 🚆 SmartCross

### Real-Time Railway Level Crossing ("Phatak") Monitoring & Prediction System
**Patiala (PTA) – Dhablan (DBN) Corridor • Punjab, India**

[![Java](https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](backend/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)](backend/pom.xml)
[![React](https://img.shields.io/badge/React-18.3-61DAFB?style=for-the-badge&logo=react&logoColor=black)](frontend/package.json)
[![Vite](https://img.shields.io/badge/Vite-5.4-646CFF?style=for-the-badge&logo=vite&logoColor=white)](frontend/vite.config.js)
[![Tailwind CSS](https://img.shields.io/badge/Tailwind-3.4-06B6D4?style=for-the-badge&logo=tailwindcss&logoColor=white)](frontend/tailwind.config.js)
[![MongoDB](https://img.shields.io/badge/MongoDB-7.0-47A248?style=for-the-badge&logo=mongodb&logoColor=white)](database/)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)](docker-compose.yml)

[Quick Start](#-quick-start) • [Architecture](#-architecture) • [Project Structure](#-project-structure) • [Features](#-features) • [Gate State Machine](#-gate-state-machine) • [API & Real-Time](#-api--real-time)

</div>

---

> [!IMPORTANT]
> **Software Prediction Disclaimer:** SmartCross has no physical gate sensors. Every crossing state (`OPEN`, `CLOSING_SOON`, `CLOSED`, `OPENING_SOON`, `UNKNOWN`) is a **real-time software prediction** derived from live train telemetry, corridor geometry, and timetable data. Unscheduled and freight trains are not predicted.

---

## ✨ What SmartCross Does

SmartCross monitors passenger trains along the **Patiala (PTA) – Dhablan (DBN)** railway corridor and predicts the status of four level crossings (*phataks*) in real time:

- 🚦 **Live Crossing Status:** Predicted `OPEN`, `CLOSING_SOON`, `CLOSED`, `OPENING_SOON`, or `UNKNOWN`
- 🚆 **Approaching Train Intel:** Train number, direction, along-track distance, and live speed
- ⏱️ **Countdown & Windows:** Estimated arrival time (ETA), closure duration, and reopening time
- 🔗 **Grouped Closures:** Tracks **Group A (19 & 20)** and **Group B (23 & 24)** with per-crossing windows and overlap flags
- 🧠 **Explainable Confidence:** Shows *what* each prediction is based on (live GPS, dead reckoning, timetable) and its confidence level

---

## 🏗️ Architecture

```mermaid
flowchart LR
  subgraph External["🌐 External Data"]
    RR["RailRadar API<br/>(/v1/trains/{n}/live)"]
    OSM[("OpenStreetMap<br/>Corridor Geometry")]
  end

  subgraph Backend["☕ backend/ (Java 21 + Spring Boot 3.3.5)"]
    SCH["Adaptive Polling<br/>Scheduler"]
    SIM["Simulation<br/>Engine"]
    ENG["Corridor & Chainage<br/>Engine"]
    PRED["5-Level Fallback<br/>Predictor + Smoother"]
    GSM["Gate State Machine<br/>+ Group Detector"]
    AL["Alert & Audit<br/>Services"]
    API["REST Controllers<br/>(:5000)"]
    WS["Socket.IO Server<br/>(:5000)"]
  end

  subgraph Database["🗄️ database/ (MongoDB 7.0)"]
    DB[("MongoDB /<br/>In-Memory Store")]
  end

  subgraph Frontend["⚛️ frontend/ (React 18 + Vite + Leaflet)"]
    UI["Dashboard · Map · Trains<br/>Analytics · Simulation · Admin"]
  end

  SCH --> RR
  RR --> ENG
  SIM --> ENG
  OSM -.seed.-> ENG
  ENG --> PRED --> GSM --> AL
  ENG --> DB
  AL --> DB
  API <--> DB
  API <--> UI
  WS -->|Live Snapshots| UI
```

---

## 📁 Project Structure

Cleanly separated into **`backend/`**, **`frontend/`**, and **`database/`** folders so each layer can be developed, containerized, or deployed independently.

<details open>
<summary><b>Click to collapse / expand folder tree</b></summary>

```text
smartcrossjava/
├── backend/                    # ☕ Java 21 + Spring Boot 3.3.5 API & Prediction Engine
│   ├── src/main/java/com/smartcross/
│   │   ├── config/             # Corridor geometry, constants, MongoDB & WebMVC config
│   │   ├── controller/         # 11 REST controllers (Admin, Alert, Analytics, Phatak, Simulation, etc.)
│   │   ├── engine/             # Corridor prediction engine
│   │   ├── gate/               # Gate state machine & grouped closure logic
│   │   ├── gis/                # Along-track chainage & distance math
│   │   ├── model/              # Domain models (Phatak, Train, GateEvent, Alert, etc.)
│   │   ├── prediction/         # 5-level fallback predictor & ETA smoother
│   │   ├── railradar/          # RailRadar API client, quota guard & schedule service
│   │   ├── repository/         # In-memory store & persistence layer
│   │   ├── security/           # JWT admin authentication & rate limiting
│   │   ├── seeds/              # Automatic startup DataSeeder
│   │   ├── simulation/         # Multi-train simulation engine & 7 scenarios
│   │   └── websocket/          # Socket.IO real-time broadcaster
│   ├── src/main/resources/     # application.properties + bundled timetable/track JSON
│   ├── src/test/java/          # Unit & integration tests
│   ├── Dockerfile
│   ├── pom.xml
│   └── mvnw / mvnw.cmd
│
├── frontend/                   # ⚛️ React 18 + Vite + Tailwind + Leaflet + Recharts
│   ├── src/
│   │   ├── components/         # CorridorMap, CrossingCard, Countdown, Layout, LoginGate
│   │   ├── context/            # AuthContext, LiveDataContext, NotificationContext
│   │   ├── lib/                # Axios API client, Socket.IO client, formatters
│   │   └── pages/              # Dashboard, Map, Trains, TrainDetail, CrossingDetail,
│   │                           # Alerts, Analytics, Simulation, Admin, Settings
│   ├── Dockerfile
│   ├── nginx.conf
│   ├── package.json
│   └── vite.config.js
│
├── database/                   # 🗄️ MongoDB 7.0 schema, init scripts & seed datasets
│   ├── init-mongo.js           # Creates collections & indexes on container startup
│   ├── docker-compose.db.yml   # Standalone MongoDB service for local dev
│   └── seed-data/              # bundledTimetable.json, corridorTrack.json, osm_track.json
│
├── docker-compose.yml          # Full-stack orchestration (MongoDB + Java Backend + React/Nginx)
├── .env.example                # Environment variable template
├── .gitignore                  # Ignores target/, node_modules/, .env, tools/, logs
└── package.json                # Root convenience scripts
```

</details>

---

## 🚀 Quick Start

Choose your preferred way to run SmartCross:

<details open>
<summary><b>🐳 Option A: Docker Compose — Full Stack (Recommended)</b></summary>

1. Copy the environment template:
   ```bash
   cp .env.example .env
   ```
2. Start **MongoDB + Java Backend + React Frontend**:
   ```bash
   docker compose up --build
   ```
3. Open **[http://localhost:8080](http://localhost:8080)** in your browser.

> [!TIP]
> Without a `RAILRADAR_API_KEY`, SmartCross starts ready for **Simulation Mode**. Open **Simulation**, sign in with your `ADMIN_PASSWORD`, and launch a scenario!

</details>

<details>
<summary><b>💻 Option B: Local Development (Without Docker)</b></summary>

**Prerequisites:** Java 21, Node.js 20+, and optionally MongoDB 7.0 (or use built-in in-memory mode).

1. **Optional — Start standalone MongoDB:**
   ```bash
   docker compose -f database/docker-compose.db.yml up -d
   ```
   *(Skip this step to use the automatic Java `InMemoryStore`.)*

2. **Start the Java Backend (`:5000`):**
   ```bash
   cd backend
   # Windows
   .\mvnw.cmd spring-boot:run
   # macOS / Linux
   ./mvnw spring-boot:run
   ```

3. **Start the React Frontend (`:5173`):**
   ```bash
   cd frontend
   npm install
   npm run dev
   ```

4. Open **[http://localhost:5173](http://localhost:5173)** (Vite automatically proxies `/api` and `/socket.io` to `http://localhost:5000`).

</details>

---

## 🚦 Gate State Machine

```mermaid
stateDiagram-v2
  [*] --> UNKNOWN
  UNKNOWN --> OPEN: Corridor clear
  OPEN --> CLOSING_SOON: Train within closing threshold
  CLOSING_SOON --> CLOSED: Live/dead-reckoned train near crossing
  CLOSED --> OPENING_SOON: Tail clears crossing + buffer
  OPENING_SOON --> OPEN: Safe clearance confirmed
  CLOSING_SOON --> OPEN: Train cleared / cancelled
```

- **Anti-flap hysteresis:** Prevents rapid oscillation between states during noisy GPS updates.
- **Safety rule:** Timetable-only predictions can trigger `CLOSING_SOON` but **never** assert `CLOSED` without live or dead-reckoned confirmation.

---

## 🌟 Features

| Layer | Highlights |
|---|---|
| **Prediction Engine** | Along-track chainage distance on OSM railway geometry, 5-level fallback, ETA smoothing with outlier rejection, staleness detection |
| **Adaptive Polling** | Timetable decides *when* to poll; train proximity decides *how often*; daily budget derived from remaining monthly RailRadar quota |
| **Simulation Mode** | Multi-train scenarios, custom speed/direction/delay/GPS-loss injection using the exact same production engine & state machine |
| **Real-Time UI** | Sequenced Socket.IO snapshots (drops duplicates/out-of-order frames), auto-reconnection with REST resync, stale-data banners |
| **Alerts & Audio** | In-app toasts, Web Audio alerts, browser notifications, mute/volume controls, server & client deduplication |
| **Analytics** | Train frequency, speed profiles, waiting time, predicted vs. observed error, API quota usage — clearly tagged **RECORDED / PREDICTED / ESTIMATED** |

---

## 🔌 API & Real-Time

<details>
<summary><b>Click to view REST Controllers & Socket.IO Events</b></summary>

### REST Controllers (`http://localhost:5000/api`)
- `PhatakController` — Crossing list, live states, and crossing details
- `TrainController` — Monitored trains, schedules, and live positions
- `PredictionController` — Active crossing & train predictions
- `SimulationController` — Start, stop, pause, and inject simulation scenarios
- `AnalyticsController` — Historical accuracy, waiting times, and API usage
- `AlertController` — Alert history and notification subscriptions
- `AdminController` — JWT login and administrative controls
- `SettingController` — Runtime threshold and system settings
- `StateController` / `SystemController` / `DebugController` — Corridor state, health, and diagnostics

### Socket.IO Events
- Server broadcasts sequenced state snapshots to connected frontend clients for zero-refresh updates on the **Dashboard**, **Live Map**, and **Crossing Detail** views.

</details>

---

## ⚙️ Configuration

<details>
<summary><b>Click to view key Environment Variables</b></summary>

| Variable | Default | Description |
|---|---|---|
| `PORT` | `5000` | Backend HTTP & Socket.IO port |
| `MONGODB_URI` | *(empty)* | MongoDB URI; leave empty for in-memory mode |
| `ALLOW_IN_MEMORY_DB` | `true` | Enables automatic `InMemoryStore` fallback |
| `ADMIN_PASSWORD` | `smartcross` | Password for Admin & Simulation login |
| `JWT_SECRET` | *(generated)* | Secret key for signing Admin JWT tokens |
| `RAILRADAR_API_KEY` | *(empty)* | Optional RailRadar API key for live telemetry |
| `CLIENT_URL` | `http://localhost:5173,...` | Allowed CORS origins |

</details>

---

## 📤 Push to GitHub

<details>
<summary><b>Ready-to-run Git commands</b></summary>

This repository already includes a `.gitignore` that excludes `backend/target/`, `frontend/node_modules/`, `.env`, `tools/`, and logs.

```bash
git add .
git commit -m "Initial commit: SmartCross (Java Backend, React Frontend, MongoDB Database)"
git branch -M main
git remote add origin https://github.com/<your-username>/<your-repo>.git
git push -u origin main
```

</details>

---

<div align="center">
  <sub>Built with ☕ Java 21, ⚛️ React 18, and 🍃 MongoDB 7.0</sub>
</div>
