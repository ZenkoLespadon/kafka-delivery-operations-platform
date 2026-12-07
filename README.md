# Kafka Real-Time Delivery Operations Platform

A backend portfolio project built around Kafka: **10 drivers deliver 50 parcels across Toulouse**, while an event pipeline updates their positions, delivery progress and projected delays in real time.

The dashboard makes the backend observable: follow road-based routes, inspect individual deliveries, and watch Kafka activity and Kafka Streams delay alerts.

## Run The Demo

With Docker running, clone the repository and run:

```bash
git clone https://github.com/ZenkoLespadon/kafka-delivery-operations-platform.git
cd kafka-delivery-operations-platform
docker compose up -d
```

Open **http://localhost:3000** once startup completes. Kafka UI is available at http://localhost:8081.

No local Java, Node.js or manual routing setup is required. The first launch downloads dependencies and OSRM road data, then prepares the routing network; **allow several minutes**. Later launches reuse the data. Internet access and free host ports are required; see [setup and troubleshooting](docs/technical-guide.md#run-the-full-demo).

## See It In Action

### Live Map And Kafka Monitoring

![Live delivery map, Kafka activity counters and Kafka Streams alerts](docs/screenshots/map-kafka-activity-stream-alerts.png)

Drivers follow OSRM road routes. The dashboard recovers missed GPS samples from PostGIS for the active delivery. The monitoring panel shows event activity and currently active Kafka Streams delay alerts.

### Driver Ranking

![Drivers sorted by projected delay](docs/screenshots/drivers-projected-delay-ranking.png)

Sort drivers by projected delay, progress, speed or status. Yellow outlines indicate positive delays up to five minutes; red indicates delays over five minutes.

### Driver Details

![Selected driver with expanded delivery information](docs/screenshots/driver-detail-panel.png)

Select a driver to focus the map and expand its parcel, pickup, delivery status, initial estimate, remaining time and projected delay. Select it again to collapse the card.

## Architecture

```mermaid
flowchart LR
    Simulator[delivery-simulator] -->|GPS and delivery events| Kafka[(Kafka)]
    OSRM[OSRM road routing] --> Simulator
    subgraph TrackingApp[tracking-service]
        Tracking[GPS consumer]
        Streams[Kafka Streams]
    end
    Kafka -->|gps-events| Tracking
    Tracking --> Redis[(Redis live state)]
    Tracking --> PostGIS[(PostgreSQL / PostGIS history)]
    Tracking -->|outbox and DLQ| Kafka
    Kafka -->|validated-delay-events| Streams
    Streams -->|delivery-alerts| Kafka
    Kafka -->|delivery-alerts| API[dashboard-api]
    Redis <-->|positions and recent alerts| API
    API --> Dashboard[Angular / Leaflet dashboard]
```

Three Spring Boot services run and restart independently. The [simulator](backend/delivery-simulator/) owns routes and parcel cycles, [tracking](backend/tracking-service/) owns GPS ingestion and delay aggregation, and the [dashboard API](backend/dashboard-api/) serves REST and STOMP. Kafka is a separate broker, not a Spring service.

**Stack:** Java 21, Spring Boot, Spring Kafka, Kafka Streams, PostgreSQL/PostGIS, Flyway, Redis, TypeScript, Angular, Leaflet, WebSocket, OSRM, Docker Compose, JUnit and Testcontainers.

### Why This Architecture?

- **Separate responsibilities.** The simulator generates delivery activity, tracking validates and persists telemetry, and the dashboard API serves live views. Tracking can restart without restarting the simulated fleet.
- **Match communication to the job.** Kafka decouples telemetry producers from consumers and retains events while tracking is unavailable. REST serves snapshots and GPS history; WebSocket pushes updates as they happen.
- **Keep the tradeoff explicit.** Independent services make failures easier to isolate, but add network calls and eventual consistency. Redis serves the current state; PostGIS retains the observed history.

## What The Backend Demonstrates

| Engineering concern | Implementation |
| --- | --- |
| Event-driven processing | Telemetry keyed by driver ID flows through Kafka. A PostgreSQL outbox relays validated delay observations to Kafka Streams. |
| Stream aggregation | Event-time, one-minute windows with a 30-second grace period aggregate unique observations by driver and simulation run. |
| Invalid and duplicate events | Invalid GPS records go to a DLQ with their original payload. A PostgreSQL unique constraint deduplicates position writes. |
| Out-of-order telemetry | Records within a 30-second tolerance are stored in history without moving live state backwards; older records go to the DLQ. |
| Storage boundaries | Redis serves live state. PostgreSQL/PostGIS persists GPS history, restores the live projection, and fills gaps in the active delivery trail after a dashboard reconnect. |
| Reproducible startup | Compose downloads/prepares OSRM once, retries interrupted downloads and waits for service readiness. |
| Automated verification | Testcontainers checks Kafka production/consumption and PostgreSQL/Redis projection; topology tests exercise delay alerts. |

The topology emits a warning after three distinct delayed observations in a window, or a critical alert when the maximum delay reaches five minutes. Updates keep the same alert ID within a window.

The dashboard removes critical alerts when the projected delay falls below five minutes and warnings when it returns to zero.

**Code to explore:** [GPS ingestion and outbox](backend/tracking-service/src/main/java/com/github/zenkolespadon/delivery/tracking/PositionStore.java), [Kafka Streams topology](backend/tracking-service/src/main/java/com/github/zenkolespadon/delivery/streams/DelayAlertTopology.java), [integration tests](backend/tracking-service/src/test/java/com/github/zenkolespadon/delivery/tracking/TrackingIntegrationTest.java).

## Try The Event Pipeline

1. Watch drivers move and select one to inspect its delivery.
2. Sort by projected delay and observe the yellow/red delay indicators.
3. Expand Kafka Activity / Stream Alerts and compare produced/consumed GPS counters.
4. Open Kafka UI to trace `gps-events` → `validated-delay-events` → `delivery-alerts` and inspect rejected events in `dead-letter-events`.

Each driver receives five parcels and stops when finished. A new cycle starts once all ten drivers have completed their deliveries.

## Tests And Verification

With Java 21, Maven and Docker available:

```bash
cd backend
mvn test
```

The suite covers GPS ingestion, DLQ, Redis recovery, and alert aggregation with Testcontainers, plus unit tests for the simulator and Kafka Streams windows. Docker image builds skip test execution.

Check a running demo with `docker compose ps -a` and http://localhost:8080/actuator/health. See the [technical guide](docs/technical-guide.md) for containerized tests, architecture details and troubleshooting.

## Scope And Tradeoffs

This is a local event-processing demo. Dispatch uses a fixed allocation per cycle; it does not solve route optimization. Replay and Grafana dashboards remain future work; an Actuator Prometheus endpoint is available.

The tracking pipeline processes Kafka-acknowledged input at least once, with idempotent position, projection and alert updates. The Compose demo uses a single Kafka broker and is not highly available.

## Stop Or Update

```bash
docker compose down                 # Stop and retain Kafka / PostGIS / Redis / OSRM data
docker compose up -d --build         # Rebuild after source changes
```

`docker compose down -v` also deletes stored data, including the prepared road network.

Repository: [backend](backend/) | [frontend](frontend/) | [OSRM setup](infra/osrm/) | [Technical guide](docs/technical-guide.md)
