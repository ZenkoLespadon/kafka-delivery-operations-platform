package com.github.zenkolespadon.delivery.simulator;

import com.github.zenkolespadon.delivery.delivery.DeliveryStatus;
import com.github.zenkolespadon.delivery.event.GeoPoint;
import com.github.zenkolespadon.delivery.parcel.ParcelStatus;

import java.time.Instant;
import java.util.List;

public class SimulatedDriver {

    private final String driverId;
    private long sequenceNumber;
    private String deliveryId;
    private String parcelId;
    private String pickupName;
    private GeoPoint pickup;
    private GeoPoint dropoff;
    private DeliveryStatus deliveryStatus;
    private ParcelStatus parcelStatus;
    private long initialEtaSeconds;
    private Instant promisedDeliveryAt;
    private double lat;
    private double lng;
    private double routeStartLat;
    private double routeStartLng;
    private double routeEndLat;
    private double routeEndLng;
    private List<GeoPoint> routeGeometry = List.of();
    private String routeSource = "NONE";
    private int routeSegmentIndex;
    private double routeDistanceKm;
    private int assignedParcels;
    private int deliveredParcels;
    private DeliveryRoutePlanner.Route dropoffRoute;
    private boolean finished;

    public SimulatedDriver(String driverId, double lat, double lng) {
        this.driverId = driverId;
        this.lat = lat;
        this.lng = lng;
    }

    public String driverId() {
        return driverId;
    }

    public String deliveryId() {
        return deliveryId;
    }

    public String parcelId() {
        return parcelId;
    }

    public String pickupName() {
        return pickupName;
    }

    public GeoPoint pickup() {
        return pickup;
    }

    public GeoPoint dropoff() {
        return dropoff;
    }

    public DeliveryStatus deliveryStatus() {
        return deliveryStatus;
    }

    public ParcelStatus parcelStatus() {
        return parcelStatus;
    }

    public long initialEtaSeconds() {
        return initialEtaSeconds;
    }

    public Instant promisedDeliveryAt() {
        return promisedDeliveryAt;
    }

    public int assignedParcels() {
        return assignedParcels;
    }

    public int deliveredParcels() {
        return deliveredParcels;
    }

    public long plannedDropoffEtaSeconds() {
        return dropoffRoute == null ? 0 : dropoffRoute.etaSeconds();
    }

    public boolean isFinished() {
        return finished;
    }

    public double lat() {
        return lat;
    }

    public double lng() {
        return lng;
    }

    public double routeStartLat() {
        return routeStartLat;
    }

    public double routeStartLng() {
        return routeStartLng;
    }

    public double routeEndLat() {
        return routeEndLat;
    }

    public double routeEndLng() {
        return routeEndLng;
    }

    public List<GeoPoint> routeGeometry() {
        return routeGeometry;
    }

    public String routeSource() {
        return routeSource;
    }

    public long nextSequenceNumber() {
        return ++sequenceNumber;
    }

    public boolean hasDelivery() {
        return deliveryId != null;
    }

    public boolean hasRouteGeometry() {
        return routeGeometry.size() > 1;
    }

    public void assignDelivery(SimulatedDelivery delivery, DeliveryRoutePlanner.Plan plan,
                               long initialEtaSeconds, Instant promisedDeliveryAt) {
        this.finished = false;
        this.deliveryId = delivery.deliveryId();
        this.parcelId = delivery.parcelId();
        this.pickupName = delivery.pickupName();
        this.pickup = delivery.pickup();
        this.dropoff = delivery.dropoff();
        this.deliveryStatus = DeliveryStatus.ASSIGNED;
        this.parcelStatus = ParcelStatus.ASSIGNED;
        this.initialEtaSeconds = initialEtaSeconds;
        this.promisedDeliveryAt = promisedDeliveryAt;
        this.dropoffRoute = plan.dropoff();
        setRoute(plan.pickup().geometry(), plan.pickup().source());
    }

    public void startNewCycle(int assignedParcels) {
        clearRoute();
        this.assignedParcels = assignedParcels;
        this.deliveredParcels = 0;
        this.finished = false;
    }

    public void markPickedUp() {
        this.deliveryStatus = DeliveryStatus.PICKED_UP;
        this.parcelStatus = ParcelStatus.PICKED_UP;
        resetRoute();
    }

    public void startDropoffRoute() {
        this.deliveryStatus = DeliveryStatus.IN_TRANSIT;
        this.parcelStatus = ParcelStatus.OUT_FOR_DELIVERY;
        setRoute(dropoffRoute.geometry(), dropoffRoute.source());
        this.dropoffRoute = null;
    }

    public void markDelivered() {
        this.deliveryStatus = DeliveryStatus.DELIVERED;
        this.parcelStatus = ParcelStatus.DELIVERED;
        this.deliveredParcels++;
        resetRoute();
    }

    public boolean isAwaitingDropoffRoute() {
        return deliveryStatus == DeliveryStatus.PICKED_UP;
    }

    public boolean isDelivered() {
        return deliveryStatus == DeliveryStatus.DELIVERED;
    }

    public void markFinished() {
        clearRoute();
        this.finished = true;
    }

    public void clearRoute() {
        this.deliveryId = null;
        this.parcelId = null;
        this.pickupName = null;
        this.pickup = null;
        this.dropoff = null;
        this.deliveryStatus = null;
        this.parcelStatus = null;
        this.initialEtaSeconds = 0;
        this.dropoffRoute = null;
        this.promisedDeliveryAt = null;
        resetRoute();
    }

    public void moveAlongRouteKm(double maxStepKm) {
        if (!hasDelivery() || routeGeometry.size() < 2) {
            return;
        }

        double remainingStepKm = maxStepKm;

        while (remainingStepKm > 0 && routeSegmentIndex < routeGeometry.size() - 1) {
            GeoPoint target = routeGeometry.get(routeSegmentIndex + 1);
            double segmentDistanceKm = RouteGeometry.distanceKm(lat, lng, target.lat(), target.lng());

            if (segmentDistanceKm <= remainingStepKm) {
                lat = target.lat();
                lng = target.lng();
                remainingStepKm -= segmentDistanceKm;
                routeSegmentIndex++;
                continue;
            }

            double ratio = remainingStepKm / segmentDistanceKm;
            lat += (target.lat() - lat) * ratio;
            lng += (target.lng() - lng) * ratio;
            remainingStepKm = 0;
        }
    }

    public boolean hasArrived() {
        return hasDelivery() && routeGeometry.size() > 1 && routeSegmentIndex >= routeGeometry.size() - 1;
    }

    public double progressPercent() {
        if (!hasDelivery()) {
            return 100;
        }

        if (deliveryStatus == DeliveryStatus.PICKED_UP || deliveryStatus == DeliveryStatus.DELIVERED) {
            return 100;
        }

        if (routeDistanceKm <= 0) {
            return 0;
        }

        double completedKm = 0;

        for (int i = 0; i < routeSegmentIndex; i++) {
            GeoPoint start = routeGeometry.get(i);
            GeoPoint end = routeGeometry.get(i + 1);
            completedKm += RouteGeometry.distanceKm(start.lat(), start.lng(), end.lat(), end.lng());
        }

        if (routeSegmentIndex < routeGeometry.size() - 1) {
            GeoPoint segmentStart = routeGeometry.get(routeSegmentIndex);
            completedKm += RouteGeometry.distanceKm(segmentStart.lat(), segmentStart.lng(), lat, lng);
        }

        double progress = completedKm / routeDistanceKm * 100.0;
        return Math.max(0, Math.min(100, progress));
    }

    public double remainingDistanceKm() {
        if (!hasDelivery() || routeGeometry.size() < 2 || routeDistanceKm <= 0) {
            return 0;
        }

        double completedKm = routeDistanceKm * progressPercent() / 100.0;
        return Math.max(0, routeDistanceKm - completedKm);
    }

    private void resetRoute() {
        this.routeGeometry = List.of();
        this.routeSource = "NONE";
        this.routeSegmentIndex = 0;
        this.routeDistanceKm = 0;
        this.routeStartLat = lat;
        this.routeStartLng = lng;
        this.routeEndLat = lat;
        this.routeEndLng = lng;
    }

    private void setRoute(List<GeoPoint> routeGeometry, String routeSource) {
        if (routeGeometry.size() < 2) {
            throw new IllegalArgumentException("A simulated route must contain at least two points");
        }

        GeoPoint start = routeGeometry.getFirst();
        GeoPoint end = routeGeometry.getLast();

        this.routeGeometry = List.copyOf(routeGeometry);
        this.routeSource = routeSource;
        this.routeSegmentIndex = 0;
        this.routeStartLat = start.lat();
        this.routeStartLng = start.lng();
        this.routeEndLat = end.lat();
        this.routeEndLng = end.lng();
        this.routeDistanceKm = RouteGeometry.lengthKm(routeGeometry);
        this.lat = start.lat();
        this.lng = start.lng();
    }
}
