# SmartCross Backend (`backend/`)

Java 21 + Spring Boot 3.3.5 backend for real-time railway level crossing prediction, adaptive RailRadar polling, simulation, and Socket.IO broadcasting.

## Tech Stack

- **Java 21** & **Spring Boot 3.3.5** (Web, WebSocket, Validation, Data MongoDB)
- **Socket.IO Server** (`io.socket:socket.io-server:4.1.2`)
- **JWT Auth** (`com.auth0:java-jwt:4.4.0`)
- **Maven Wrapper** (`mvnw` / `mvnw.cmd`)

## Run Locally

```bash
# Windows
.\mvnw.cmd spring-boot:run

# macOS / Linux
./mvnw spring-boot:run
```

Runs on **http://localhost:5000** by default.

## Run Tests

```bash
# Windows
.\mvnw.cmd test

# macOS / Linux
./mvnw test
```

## Build JAR

```bash
./mvnw clean package -DskipTests
```
