# Technical Guide

Backend/event-driven portfolio project that simulates a same-day delivery operation in Toulouse, France.

The system generates drivers and parcels, dispatches deliveries, streams GPS events through Kafka, stores live state in Redis, persists position history in PostgreSQL/PostGIS, and exposes a real-time dashboard with Leaflet and WebSocket updates.

## Quick Start

With Docker Desktop running, clone the repository and start the demo:

```bash
git clone https://github.com/ZenkoLespadon/kafka-delivery-operations-platform.git
cd kafka-delivery-operations-platform
docker compose up -d
```

Open http://localhost:3000 once startup completes. No local Java, Node.js or manual OSRM setup is required. The first launch builds the application and downloads/prepares the road network, so allow several minutes; the exact duration depends on your machine and connection.

See [startup details](#run-the-full-demo), [troubleshooting](#troubleshooting), [screenshots](#screenshots), and [Kafka architecture](#kafka-architecture).

## What It Demonstrates

- Event-driven backend design with Kafka topics and JSON events.
- Kafka Streams delay-window aggregation on validated, deduplicated GPS observations.
- Real-time state projection from Kafka events into Redis.
- Geospatial history storage with PostgreSQL/PostGIS.
- WebSocket push updates for a live operations dashboard.
- Road-based simulation using OSRM, with routing readiness checks before backend startup.
- Delivery lifecycle transitions: assigned, pickup reached, in transit, delivered.
- Event robustness: validation, deduplication, out-of-order detection, dead-letter events.
- Integration testing with Testcontainers for Kafka, Redis and PostgreSQL/PostGIS.

## Current Demo Scope

- 10 simulated drivers.
- 50 parcels per delivery cycle.
- Each driver receives 5 parcels for the cycle.
- Drivers stop with status `FINISHED` when their queue is complete.
- A new 50-parcel cycle starts once all drivers are finished.
- Live dashboard shows driver positions, routes, pickups, dropoffs, parcel status and delivery progress. Expand a driver to inspect speed, initial estimate, remaining time and projected delay.
- Delay severity:
  - white: no delay;
  - yellow: positive delay up to 5 minutes;
  - red: delay over 5 minutes.

## Screenshots

### Real-Time Map With Kafka Activity

![Real-time delivery map with Kafka Activity and Streams Alerts](screenshots/map-kafka-activity-stream-alerts.png)

The main dashboard shows live driver positions on a Leaflet map, pickup markers, road-based routes, and the Kafka monitoring panel. `Kafka Activity` exposes event throughput and topic activity, while `Streams Alerts` shows delay alerts produced by the Kafka Streams aggregation topology.

### Driver Ranking By Projected Delay

![Driver list ranked by projected delay](screenshots/drivers-projected-delay-ranking.png)

Drivers can be sorted by operational criteria such as projected delay, progress, speed, status, or last update. The compact driver list keeps the dashboard readable while still showing each driver's parcel status and delivery progress.

### Expanded Driver Details

![Expanded driver detail panel](screenshots/driver-detail-panel.png)

Clicking a driver expands the card with detailed live state: speed, active parcel, pickup point, delivery status, initial estimate, remaining time, projected delay, position, pickup/dropoff coordinates, destination, and last update time. The same click also focuses the map on that driver.

## Architecture

```mermaid
flowchart LR
    Simulator[delivery-simulator]
    Kafka[(Kafka)]
    subgraph TrackingApp[tracking-service]
        Tracking[GPS consumer]
        Outbox[Outbox relay]
        Streams[Kafka Streams]
    end
    Redis[(Redis live state)]
    Postgres[(PostgreSQL / PostGIS)]
    API[dashboard-api]
    Frontend[Angular + Leaflet]
    OSRM[OSRM routing service]

    OSRM --> Simulator
    Simulator -->|GPS, assignment, ETA, geofence| Kafka
    Kafka -->|gps-events| Tracking
    Tracking -->|live projection| Redis
    Tracking -->|positions, cursors, outbox| Postgres
    Tracking -->|dead-letter-events| Kafka
    Postgres --> Outbox
    Outbox -->|validated-delay-events| Kafka
    Kafka -->|validated-delay-events| Streams
    Streams -->|delivery-alerts| Kafka
    Kafka -->|delivery-alerts| API
    Redis <-->|positions and recent alerts| API
    API -->|REST and STOMP| Frontend
```

| Application | Owns | Runtime dependencies |
| --- | --- | --- |
| `delivery-simulator` | Driver and parcel cycles, route advance, ETA and geofence simulation | Kafka, OSRM |
| `tracking-service` | GPS validation, PostGIS history, latest driver cursor, Redis position projection, Kafka Streams delay alerts | Kafka, PostgreSQL, Redis |
| `dashboard-api` | REST, STOMP, and the recent-alert Redis projection | Kafka, Redis; bounded HTTP polling of the other services for activity counters only |

Each application has its own Spring Boot entry point and Docker image. There are no Java dependencies between the executable modules; `contracts` is a plain JAR with event and read model contracts and a counter helper. Kafka is an independent broker. Kafka Streams is a library running inside `tracking-service`, not another broker or application.

## Tech Stack

| Area | Technology |
| --- | --- |
| Backend | Java 21, Spring Boot, Spring Kafka, Spring WebSocket |
| Frontend | TypeScript, Angular, Leaflet |
| Messaging | Kafka |
| Stream processing | Kafka Streams |
| Live state | Redis |
| History | PostgreSQL, PostGIS, Flyway, Spring JdbcClient |
| Routing | OSRM |
| Local infra | Docker Compose |
| Testing | JUnit, Spring Boot Test, Testcontainers |
| Observability hooks | Spring Actuator, Prometheus metrics endpoint |

## Repository Layout

```text
.
+-- backend/              # Maven reactor: contracts, delivery-simulator, tracking-service, dashboard-api
+-- frontend/             # Angular dashboard and Nginx proxy
+-- docs/screenshots/     # Dashboard screenshots used in this README
+-- infra/osrm/           # OSRM data location and setup notes
+-- scripts/              # OSRM preprocessing scripts
`-- docker-compose.yml    # Local platform
```

## Prerequisites

- Docker Desktop with Docker Compose v2, or Docker Engine with the Compose v2 plugin.
- Git.
- Internet access for the initial image/dependency/OSM downloads and for OpenStreetMap map tiles.
- Available host ports: 3000, 5000, 5433, 6379, 8080, 8081 and 9092.
- Optional for local non-Docker development:
  - Java 21
  - Maven 3.9+
  - Node.js 24 for the frontend (`npm ci`, then `npm run dev` from `frontend/`)

## First-Time Setup

Compose automatically downloads and prepares OSRM data in the `osrm-data` Docker volume. No manual setup is required. Follow the first-start progress with `docker compose logs -f osrm-download osrm-init osrm`. Preparation can take several minutes and is reused on subsequent starts.

Interrupted downloads are retried up to six times, resuming the partial file when supported by the server. If all attempts fail, rerun `docker compose up -d` to resume; keep the volume so downloaded data is retained.

The optional `scripts/setup-osrm.*` utilities remain available for manual setups outside Compose. They are not needed for the demo.

## Run The Full Demo

Start everything:

```bash
docker compose up -d
```

On a fresh clone, Compose builds missing application images automatically. The first start downloads base images, Java/Node dependencies and OSRM data, so it can take several minutes. Maven, npm and Angular caches speed up subsequent builds. After changing source code or pulling updates, run `docker compose up -d --build` to rebuild existing images.

The frontend image serves the Angular build with Nginx and proxies `/api/` and `/ws` to `dashboard-api`. The Angular development server proxies the same paths to `localhost:8080`.

Compose manages container and network names within each project. Run the command from the cloned repository directory with Docker running and the published ports free. The frontend starts after the dashboard API is healthy. The one-shot `kafka-init` job creates the application topics before the Java services start.

The default Compose stack uses its Docker volume rather than the host files generated by the optional scripts. If routing fails, check `docker compose logs osrm-download osrm-init osrm`. The simulator waits for OSRM readiness; the dashboard API can start independently.

Open:

- Dashboard: http://localhost:3000
- Dashboard API health: http://localhost:8080/actuator/health
- Kafka UI: http://localhost:8081
- Prometheus metrics endpoint: http://localhost:8080/actuator/prometheus

Stop everything:

```bash
docker compose down
```

Reset local data:

```bash
docker compose down -v
```

This also deletes OSRM data: the next start downloads and prepares the road network again. Use `docker compose down` to retain it.

Kafka, PostgreSQL, Redis and OSRM all use named volumes. Restarting just the simulator starts a new simulation run; the tracker switches the Redis projection when it receives that run's first GPS record. Restarting tracking or the dashboard does not start a new simulation.

When updating an existing installation, Flyway preserves the existing `driver_positions` table. If you also need to keep records from the old broker, identify its mounted data volume before removing the container. Stop the broker and copy the data to the new named `kafka-data` volume; Compose does not import it automatically. Run `docker compose up -d --build --remove-orphans` to replace the old single-backend container without deleting volumes.

## Troubleshooting

Check service status and initialization logs:

```bash
docker compose ps -a
docker compose logs --tail=80 kafka-init osrm-download osrm-init osrm delivery-simulator tracking-service dashboard-api
```

- `kafka-init`, `osrm-download` and `osrm-init` ending with exit code 0 is expected: they are initialization jobs.
- If curl reports `Connection reset by peer` (error 56), download retries retain the partial file. After exhausted retries, run `docker compose up -d` again; avoid deleting volumes.
- If port 3000 is unavailable, check that startup has completed and that no other application or copy of this demo occupies the published ports.
- `network ... not found` indicates an existing container references a deleted Docker network. Recover that local installation with `docker compose down` followed by `docker compose up -d`. This keeps named volumes.
- After pulling code changes, use `docker compose up -d --build` to rebuild existing application images.

## Quick Verification

Dashboard API health:

```bash
curl http://localhost:8080/actuator/health
```

Live drivers:

```bash
curl http://localhost:8080/api/drivers/live
```

Expected live state after startup:

- 10 drivers.
- `totalParcels = 50`.
- `driverAssignedParcels = 5` per driver.
- `activeParcels` starts around 10.
- `pendingParcels` starts around 40 once each driver has one active parcel.
- Driver positions update every few seconds.
- Active routes have `routeSource = OSRM` and a multi-point `routeGeometry`.

The dashboard loads the observed GPS trail on initial display and backfills missing sequences after a reconnect or a tab resume. `GET /api/drivers/{driverId}/trail` accepts `runId`, `deliveryId`, optional `from`, and `through` (inclusive sequence bounds). The dashboard API checks the active assignment in Redis and forwards the read to the tracking service, which queries PostGIS. The map keeps up to 1,000 recent samples per active delivery and never connects across missing or implausible samples. The planned OSRM route is a separate layer.

Kafka topics to inspect in Kafka UI:

- `gps-events`
- `delivery-events`
- `eta-updated`
- `geofence-events`
- `validated-delay-events`
- `delivery-alerts`
- `dead-letter-events`

Redis keys to inspect:

- `{tracking:live:v1}:drivers`: hash of latest positions keyed by driver ID.
- `{tracking:live:v1}:run` and `{tracking:live:v1}:versions`: active session and per-driver versions.
- `{dashboard:alerts:v1}:index` and `{dashboard:alerts:v1}:payloads`: recent alerts, keyed by alert ID.

PostgreSQL table to inspect:

- `driver_positions`

Example:

```bash
docker compose exec postgres psql -U delivery -d delivery
```

```sql
select driver_id, delivery_id, speed_kmh, event_timestamp
from driver_positions
order by event_timestamp desc
limit 10;
```

## Demo Walkthrough

1. Open http://localhost:3000.
2. Confirm 10 drivers appear on the map.
3. Watch driver markers move along road-based routes.
4. Check pickup markers, dropoff markers and route polylines.
5. Use the right panel to sort by delay, progress, speed or status.
6. Click a driver in the list to focus the map on that driver.
7. Click the same driver again to unselect and return to the default map view.
8. Wait for traffic effects to create small delays.
9. Confirm delay coloring:
   - yellow for delays up to 5 minutes;
   - red for delays over 5 minutes.
10. Check the `Kafka Activity` panel in the dashboard.
11. Confirm `gps-events` counters increase and recently touched topics update.
12. Wait for a delayed driver and confirm a `Streams Alerts` item appears.
13. Open Kafka UI and inspect `gps-events`, `delivery-events`, `eta-updated`, `geofence-events` and `delivery-alerts`.
14. Query PostgreSQL to confirm position history is being persisted.

## Event Flow

1. The simulator calculates both OSRM route legs in a bounded worker pool and publishes assignments once a plan is ready. A failed request leaves the parcel queued while other drivers continue.
2. The simulator moves drivers using elapsed time and publishes `gps-events` keyed by driver ID. Its configured tick interval is two seconds.
3. Tracking validates the Kafka key and GPS payload. Invalid JSON, unsupported versions and too-old positions go to `dead-letter-events` with their original payload and source topic/partition/offset in the DLQ ID.
4. Tracking locks the driver's PostgreSQL cursor, inserts history once per `eventId`, and commits the live cursor and eligible delay observation in the same transaction. An out-of-order position up to 30 seconds behind the latest is history-only.
5. After commit, tracking updates Redis using an atomic run/version check. A Kafka retry can repair an interrupted update; the tracker also periodically rebuilds missing live state from PostgreSQL.
6. The outbox relay waits for Kafka acknowledgement before deleting a pending row. Kafka Streams groups the observations into event-time windows. The dashboard API acknowledges alerts only after writing them to Redis, then exposes their latest versions over REST and STOMP.

## Kafka Architecture

Kafka is the event backbone. Simulator and tracking do not call each other over HTTP:

| Topic | Producer | Consumer | Purpose |
| --- | --- | --- | --- |
| `gps-events` | Delivery simulator | Tracking consumer | Raw driver telemetry keyed by driver ID. |
| `delivery-events` | Delivery simulator | Kafka UI / future services | Delivery assignment lifecycle events. |
| `eta-updated` | Delivery simulator | Kafka UI / future services | ETA updates generated during movement. |
| `geofence-events` | Delivery simulator | Kafka UI / future services | Pickup/dropoff arrival events. |
| `validated-delay-events` | Tracking outbox relay | Kafka Streams | Observations from new, validated positions eligible for live state. |
| `delivery-alerts` | Kafka Streams | Dashboard alert consumer | Aggregated operational alerts. |
| `dead-letter-events` | Tracking consumer | Kafka UI / future replay tooling | Invalid or rejected input events. |

The dashboard exposes this Kafka activity directly:

- GPS produced and consumed counters.
- GPS events per second over the last 30 seconds.
- Delivery assignment, ETA, geofence, alert and DLQ counters.
- Recently touched Kafka topics.
- Recent Kafka Streams alerts from `delivery-alerts`.

## Kafka Streams Topology

The project includes a focused Kafka Streams topology:

```text
validated-delay-events
  -> group by (simulationRunId, driverId)
  -> one-minute event-time windows with a 30-second grace period
  -> count unique observations, max delay, average delay
  -> publish DRIVER_DELAY_WINDOW alerts to delivery-alerts
```

Alert rules:

- `WARNING`: at least 3 distinct delayed observations for the same driver in a one-minute window.
- `CRITICAL`: max delay reaches 5 minutes or more in the window.

An alert ID identifies a driver and window within a simulation run. Subsequent aggregate updates keep the same ID. The topology itself does not query Redis or PostgreSQL.

### Example Events

`gps-events` (abridged example; the full payload also carries route geometry, pickup/dropoff and cycle counters):

```json
{
  "eventId": "evt_001",
  "driverId": "driver_4",
  "deliveryId": "delivery_18",
  "parcelId": "parcel_18",
  "lat": 43.6045,
  "lng": 1.444,
  "speedKmh": 27.5,
  "status": "DRIVING",
  "deliveryStatus": "IN_TRANSIT",
  "parcelStatus": "OUT_FOR_DELIVERY",
  "currentEtaSeconds": 420,
  "delaySeconds": 90,
  "eventTimestamp": "2026-07-06T10:15:00Z",
  "producedAt": "2026-07-06T10:15:01Z",
  "sequenceNumber": 123,
  "schemaVersion": 1,
  "simulationRunId": "run-1",
  "simulationStartedAt": "2026-07-06T10:00:00Z"
}
```

`delivery-alerts`:

```json
{
  "eventId": "delay-window-run-1:driver_4:1783332900000",
  "alertType": "DRIVER_DELAY_WINDOW",
  "driverId": "driver_4",
  "deliveryId": null,
  "message": "Driver driver_4: 3 delayed observations in a one-minute window. Max delay = 180 s, average delay = 150 s.",
  "severity": "WARNING",
  "eventTimestamp": "2026-07-06T10:15:40Z"
}
```

`dead-letter-events`:

```json
{
  "deadLetterId": "gps-events-2-42",
  "originalEventId": "evt_invalid_001",
  "originalEventType": "GpsEvent",
  "reason": "Invalid GPS or route coordinates",
  "payload": "{...}",
  "failedAt": "2026-07-06T10:17:00Z"
}
```

## Data Model

The current persisted history focuses on driver positions:

- event id
- driver id
- delivery id
- geospatial point
- speed
- driver status
- event timestamp
- produced timestamp
- sequence number and simulation run ID

The `tracking_driver_cursor` table stores the latest accepted position and its serialized dashboard projection per driver. The `gps_delay_outbox` table holds observations that still need to reach Kafka.

Live Redis state contains the richer dashboard projection: parcel id, pickup/dropoff, route geometry, ETA, delay, traffic, progress and cycle counters.

## Tests

With Java 21 and Maven 3.9+ installed, run the full backend suite from the repository root. Docker must be running for Testcontainers; the demo stack itself does not need to be started:

```bash
cd backend
mvn test
```

To run unit/topology tests without starting integration containers:

```bash
mvn '-Dtest=!*IntegrationTest' test
```

Alternatively, from the repository root on Docker Desktop, run Maven in a container (Bash syntax):

```bash
docker run --rm \
  -e TESTCONTAINERS_RYUK_DISABLED=true \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -v "${PWD}:/app" \
  -w /app/backend \
  -v delivery-maven-cache:/root/.m2 \
  maven:3.9.9-eclipse-temurin-21 mvn -B test
```

On Windows PowerShell:

```powershell
docker run --rm `
  -e TESTCONTAINERS_RYUK_DISABLED=true `
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal `
  -v /var/run/docker.sock:/var/run/docker.sock `
  -v "${PWD}:/app" `
  -w /app/backend `
  -v delivery-maven-cache:/root/.m2 `
  maven:3.9.9-eclipse-temurin-21 mvn -B test
```

These containerized commands use Docker Desktop's `host.docker.internal` networking. On native Linux, prefer the local Maven command above. Ryuk cleanup is disabled in these commands; Testcontainers normally stops its test containers on completion, but an interrupted run may leave them behind.

The test suite includes:

- Testcontainers coverage for Kafka ingestion, PostGIS storage, Redis projection recovery, DLQ and the delay outbox.
- Kafka Streams topology tests for thresholds, duplicate observations, session isolation and late records.
- Redis integration test for recent alert updates and retention.
- Simulator tests for independent route planning, OSRM failure recovery and projected delay.

Compile the frontend and backend images (these builds skip backend test execution):

```bash
docker compose build delivery-simulator tracking-service dashboard-api frontend
```

## Design Choices

- Three applications are enough to demonstrate ownership and independent restarts. Kafka Streams stays with tracking; there is no separate dispatcher or Streams deployment.
- Redis stores live state only. PostgreSQL/PostGIS stores historical positions.
- OSRM provides realistic route geometry. Compose waits for a successful routing response before starting the simulator. Artificial routes are only available when OSRM is explicitly disabled.
- Delivery assignment is intentionally simple: parcels are distributed across drivers for a fixed cycle. This avoids turning the MVP into a complex routing optimization project.
- The dashboard is operational rather than marketing-oriented: dense state, sorting, map interaction and live metrics.

## Known Limitations

- Kafka Streams is intentionally limited to delay-window alert aggregation. Most state projection is still handled by Spring Kafka consumers for MVP simplicity.
- Spring Actuator exposes Prometheus-format metrics; a Prometheus/Grafana deployment is not included.
- Replay of a completed delivery is not implemented yet.
- Assignment optimization is intentionally basic for the MVP.
- Kafka, PostgreSQL and Redis do not share a transaction. The tracking pipeline expects at-least-once delivery for Kafka-acknowledged input, and projections are idempotent. The simulator does not durably buffer messages that it could not publish to Kafka.
- There is one simulated fleet and one Kafka broker. The local demo is not designed for high availability or multiple active simulator instances.
- The demo has no authentication and uses development database credentials. It is intended for local demonstration.

## Possible Next Steps

- Add Grafana dashboards for event throughput, DLQ count and processing latency.
- Add more Kafka Streams windows for out-of-order handling and cross-driver aggregate delay metrics.
- Add replay by delivery id from persisted history or compacted Kafka events.
- Add a real parcel detail page.
- Add a short demo video/GIF to the README.
- Add CI for backend tests and frontend build.
