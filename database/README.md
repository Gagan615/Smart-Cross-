# SmartCross Database (`database/`)

MongoDB 7.0 schema, initialization script, standalone Docker Compose, and seed/reference datasets for **SmartCross**.

## Contents

- `init-mongo.js` — Creates collections and indexes in the `smartcross` database on first MongoDB startup.
- `docker-compose.db.yml` — Standalone MongoDB 7.0 container for local development (`localhost:27017`).
- `seed-data/` — Reference corridor & timetable datasets:
  - `bundledTimetable.json` — Bundled passenger train schedules for the Patiala (PTA) – Dhablan (DBN) corridor.
  - `corridorTrack.json` — Prebuilt corridor track chainage geometry.
  - `osm_track.json` — Raw OpenStreetMap railway geometry export.

## Collections

| Collection | Purpose |
|---|---|
| `phataks` | Level crossing metadata, coordinates, chainage, and live predicted state |
| `trains` | Monitored trains, direction, source/destination stations |
| `train_schedules` | Timetable stops and corridor running days |
| `train_phatak_mappings` | Train-to-crossing sequence and entry distances |
| `predictions` / `phatak_predictions` | Per-train and per-crossing ETA & closure predictions |
| `gate_events` | Recorded gate state transitions |
| `alerts` | Generated crossing closure & warning alerts |
| `audit_logs` | Admin and system audit trail |
| `historical_train_observations` | Historical speed and delay observations |
| `prediction_evaluations` | Predicted vs. observed arrival accuracy metrics |
| `train_live_snapshots` | Live train position snapshots |
| `system_settings` | Runtime configuration overrides |
| `notification_subscriptions` | Client notification preferences |

## Quick Start (Standalone MongoDB)

```bash
docker compose -f database/docker-compose.db.yml up -d
```

Then set in `backend/.env` or environment:

```env
MONGODB_URI=mongodb://localhost:27017/smartcross
ALLOW_IN_MEMORY_DB=false
```

> **In-Memory Mode:** If `MONGODB_URI` is left empty, the Java backend automatically uses `InMemoryStore` (`ALLOW_IN_MEMORY_DB=true`) and seeds reference data via `DataSeeder` on startup — no external database required for quick testing.
