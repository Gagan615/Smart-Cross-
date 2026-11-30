# SmartCross Frontend (`frontend/`)

React 18 + Vite + Tailwind CSS + Leaflet + Recharts dashboard for real-time railway crossing monitoring, simulation, and analytics.

## Tech Stack

- **React 18** + **React Router 6**
- **Vite 5** & **Tailwind CSS 3**
- **Leaflet** + **React-Leaflet** (live corridor map)
- **Recharts** (analytics & prediction accuracy charts)
- **Socket.IO Client** + **Axios** (real-time updates & REST API)

## Run Locally

```bash
npm install
npm run dev
```

Runs on **http://localhost:5173** and proxies `/api` and `/socket.io` to `http://localhost:5000`.

## Build for Production

```bash
npm run build
```
