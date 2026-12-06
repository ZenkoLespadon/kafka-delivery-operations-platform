package com.github.zenkolespadon.delivery.simulator;

import com.github.zenkolespadon.delivery.delivery.DeliveryStatus;
import com.github.zenkolespadon.delivery.driver.DriverStatus;
import com.github.zenkolespadon.delivery.event.DeliveryAssignedEvent;
import com.github.zenkolespadon.delivery.event.EtaUpdatedEvent;
import com.github.zenkolespadon.delivery.event.GeoPoint;
import com.github.zenkolespadon.delivery.event.GeofenceEvent;
import com.github.zenkolespadon.delivery.event.GpsEvent;
import com.github.zenkolespadon.delivery.parcel.ParcelStatus;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.RejectedExecutionException;

@Component
@EnableConfigurationProperties({DeliverySimulationProperties.class, RoutingProperties.class})
public class DeliverySimulatorScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(DeliverySimulatorScheduler.class);
    private static final Duration ROUTE_RETRY_DELAY = Duration.ofSeconds(10);

    private final DeliverySimulationProperties properties;
    private final SimulationEventPublisher events;
    private final DeliveryRoutePlanner routes;
    private final TrafficSimulation traffic = new TrafficSimulation();
    private final List<SimulatedDriver> drivers = new ArrayList<>();
    private final Map<String, CompletableFuture<DeliveryRoutePlanner.Plan>> planning = new HashMap<>();
    private final Map<String, Instant> retryAfter = new HashMap<>();
    private final String simulationRunId = UUID.randomUUID().toString();
    private final Instant simulationStartedAt = Instant.now();
    private Map<String, Queue<SimulatedDelivery>> queues = Map.of();
    private long previousTickNanos;
    private int cycleNumber;
    private boolean publishingStarted;

    public DeliverySimulatorScheduler(DeliverySimulationProperties properties,
                                      SimulationEventPublisher events, DeliveryRoutePlanner routes) {
        this.properties = properties;
        this.events = events;
        this.routes = routes;
    }

    @PostConstruct
    void initializeDrivers() {
        if (!properties.enabled()) return;
        for (int i = 0; i < properties.driverCount(); i++) {
            GeoPoint spawn = CyclePlanner.spawn(i);
            drivers.add(new SimulatedDriver("driver_%d".formatted(i + 1), spawn.lat(), spawn.lng()));
        }
        startNewCycle();
    }

    @Scheduled(fixedDelayString = "${app.simulation.publish-interval-ms}")
    void publishGpsEvents() {
        if (drivers.isEmpty()) return;
        if (!publishingStarted) {
            publishingStarted = events.topicsReady();
            if (!publishingStarted) return;
        }
        if (drivers.stream().allMatch(SimulatedDriver::isFinished)) startNewCycle();

        long tickNanos = System.nanoTime();
        double interval = properties.publishIntervalMs() / 1000.0;
        double elapsed = previousTickNanos == 0 ? interval : (tickNanos - previousTickNanos) / 1_000_000_000.0;
        previousTickNanos = tickNanos;
        // Bound catch-up after a long pause while keeping ordinary ticks in real time.
        double elapsedSeconds = Math.min(elapsed, 2 * interval);
        Instant now = Instant.now();
        List<DriverTick> samples = new ArrayList<>(drivers.size());

        for (SimulatedDriver driver : drivers) {
            double multiplier = traffic.multiplier(driver, now);
            double speed = traffic.speedKmh(driver, multiplier);
            boolean moved = advance(driver, speed * elapsedSeconds / 3600, now);
            samples.add(new DriverTick(driver, multiplier, moved ? speed : 0));
        }

        FleetSummary summary = fleetSummary();
        for (DriverTick sample : samples) {
            publishGpsEvent(sample.driver(), sample, now, summary);
        }
    }

    private boolean advance(SimulatedDriver driver, double stepKm, Instant now) {
        if (driver.isFinished()) return false;
        if (driver.isDelivered()) driver.clearRoute();
        if (!driver.hasDelivery()) {
            assignNextDelivery(driver, now);
            return false;
        }
        if (driver.isAwaitingDropoffRoute()) {
            driver.startDropoffRoute();
            return false;
        }

        driver.moveAlongRouteKm(stepKm);
        if (driver.hasArrived()) {
            handleRouteArrival(driver);
        }
        return true;
    }

    private void assignNextDelivery(SimulatedDriver driver, Instant now) {
        String driverId = driver.driverId();
        Queue<SimulatedDelivery> queue = queues.get(driverId);
        if (queue.isEmpty()) {
            driver.markFinished();
            return;
        }

        CompletableFuture<DeliveryRoutePlanner.Plan> task = planning.get(driverId);
        if (task == null) {
            if (now.isBefore(retryAfter.getOrDefault(driverId, Instant.EPOCH))) return;
            try {
                planning.put(driverId, routes.plan(new GeoPoint(driver.lat(), driver.lng()), queue.element()));
            } catch (RejectedExecutionException full) {
                retryAfter.put(driverId, now.plusSeconds(2));
            }
            return;
        }
        if (!task.isDone()) return;
        planning.remove(driverId);

        DeliveryRoutePlanner.Plan plan;
        try {
            plan = task.join();
        } catch (CompletionException failure) {
            retryAfter.put(driverId, now.plus(ROUTE_RETRY_DELAY));
            LOG.warn("Routing unavailable for {} and {}; parcel remains queued: {}",
                    driverId, queue.element().parcelId(), failure.getCause().getMessage());
            return;
        }

        var delivery = queue.remove();
        long initialSeconds = DeliveryEstimates.initialSeconds(plan);
        driver.assignDelivery(delivery, plan, initialSeconds, now.plusSeconds(initialSeconds));
        retryAfter.remove(driverId);
        events.assigned(new DeliveryAssignedEvent(UUID.randomUUID().toString(), delivery.deliveryId(),
                driverId, delivery.pickup(), delivery.dropoff(), initialSeconds, now));
    }

    private void publishGpsEvent(SimulatedDriver driver, DriverTick sample, Instant now, FleetSummary summary) {
        double trafficMultiplier = sample.trafficMultiplier();
        double speedKmh = sample.speedKmh();
        long currentEtaSeconds = DeliveryEstimates.remainingSeconds(driver, trafficMultiplier, speedKmh);
        long delaySeconds = DeliveryEstimates.delaySeconds(driver, currentEtaSeconds, now);
        boolean delayed = delaySeconds > 0;

        var event = new GpsEvent(
                UUID.randomUUID().toString(),
                driver.driverId(),
                driver.deliveryId(),
                driver.parcelId(),
                driver.lat(),
                driver.lng(),
                driver.routeStartLat(),
                driver.routeStartLng(),
                driver.routeEndLat(),
                driver.routeEndLng(),
                driver.pickup(),
                driver.pickupName(),
                driver.dropoff(),
                driver.routeGeometry(),
                driver.routeSource(),
                driver.deliveryStatus(),
                delayed && driver.parcelStatus() != null && driver.parcelStatus() != ParcelStatus.DELIVERED
                        ? ParcelStatus.DELAYED
                        : driver.parcelStatus(),
                driver.initialEtaSeconds(),
                currentEtaSeconds,
                delaySeconds,
                0,
                delayed,
                trafficMultiplier,
                CyclePlanner.PARCELS_PER_CYCLE,
                summary.pending(),
                summary.active(),
                summary.delivered(),
                driver.assignedParcels(),
                driver.deliveredParcels(),
                summary.remainingSeconds(),
                driver.progressPercent(),
                speedKmh,
                delayed ? DriverStatus.DELAYED : driverStatus(driver),
                now,
                now,
                driver.nextSequenceNumber(),
                1,
                simulationRunId,
                simulationStartedAt
        );

        events.gps(event);

        if (event.deliveryId() != null && currentEtaSeconds > 0) {
            events.eta(new EtaUpdatedEvent(
                    UUID.randomUUID().toString(),
                    event.deliveryId(),
                    event.driverId(),
                    currentEtaSeconds,
                    now
            ));
        }
    }

    private DriverStatus driverStatus(SimulatedDriver driver) {
        if (driver.isFinished()) {
            return DriverStatus.FINISHED;
        }

        if (!driver.hasDelivery()) {
            return DriverStatus.AVAILABLE;
        }

        if (driver.deliveryStatus() == DeliveryStatus.DELIVERED) {
            return DriverStatus.AVAILABLE;
        }

        if (driver.deliveryStatus() == DeliveryStatus.IN_TRANSIT) {
            return DriverStatus.DELIVERING;
        }

        return DriverStatus.DRIVING;
    }

    private void handleRouteArrival(SimulatedDriver driver) {
        if (driver.deliveryStatus() == DeliveryStatus.ASSIGNED) {
            driver.markPickedUp();
            publishGeofenceEvent(driver, "PICKUP_REACHED", driver.pickup(), DeliveryStatus.PICKED_UP);
            return;
        }

        if (driver.deliveryStatus() == DeliveryStatus.IN_TRANSIT) {
            driver.markDelivered();
            publishGeofenceEvent(driver, "DROPOFF_REACHED", driver.dropoff(), DeliveryStatus.DELIVERED);
        }
    }

    private void publishGeofenceEvent(
            SimulatedDriver driver,
            String geofenceType,
            GeoPoint location,
            DeliveryStatus deliveryStatus
    ) {
        if (driver.deliveryId() == null || location == null) {
            return;
        }

        events.geofence(new GeofenceEvent(
                UUID.randomUUID().toString(),
                driver.deliveryId(),
                driver.driverId(),
                geofenceType,
                location,
                deliveryStatus,
                Instant.now()
        ));
    }

    private void startNewCycle() {
        queues = CyclePlanner.plan(drivers, simulationRunId, ++cycleNumber);
        traffic.clear();
        retryAfter.clear();
    }

    private FleetSummary fleetSummary() {
        int pending = queues.values().stream().mapToInt(Queue::size).sum();
        int active = (int) drivers.stream().filter(driver -> driver.hasDelivery() && !driver.isDelivered()).count();
        int delivered = drivers.stream().mapToInt(SimulatedDriver::deliveredParcels).sum();
        long remaining = DeliveryEstimates.operationSeconds(pending + active, drivers.size());
        return new FleetSummary(pending, active, delivered, remaining);
    }

    private record DriverTick(SimulatedDriver driver, double trafficMultiplier, double speedKmh) {
    }

    private record FleetSummary(int pending, int active, int delivered, long remainingSeconds) {
    }
}
