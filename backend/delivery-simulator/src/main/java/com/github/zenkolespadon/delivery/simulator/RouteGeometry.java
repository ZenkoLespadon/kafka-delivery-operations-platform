package com.github.zenkolespadon.delivery.simulator;

import com.github.zenkolespadon.delivery.event.GeoPoint;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

final class RouteGeometry {
    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double STREET_GRID_DEGREES = 0.0025;

    private RouteGeometry() {
    }

    static double lengthKm(List<GeoPoint> points) {
        double km = 0;
        for (int i = 1; i < points.size(); i++) {
            GeoPoint a = points.get(i - 1);
            GeoPoint b = points.get(i);
            km += distanceKm(a.lat(), a.lng(), b.lat(), b.lng());
        }
        return km;
    }

    static double distanceKm(double startLat, double startLng, double endLat, double endLng) {
        double deltaLat = Math.toRadians(endLat - startLat);
        double deltaLng = Math.toRadians(endLng - startLng);
        double a = Math.sin(deltaLat / 2) * Math.sin(deltaLat / 2)
                + Math.cos(Math.toRadians(startLat)) * Math.cos(Math.toRadians(endLat))
                * Math.sin(deltaLng / 2) * Math.sin(deltaLng / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(Math.min(1, a)));
    }

    static List<GeoPoint> fallback(double startLat, double startLng, double endLat, double endLng) {
        double midLat = snapToGrid((startLat + endLat) / 2.0);
        double midLng = snapToGrid((startLng + endLng) / 2.0);

        if (ThreadLocalRandom.current().nextBoolean()) {
            return List.of(
                    new GeoPoint(startLat, startLng),
                    new GeoPoint(startLat, midLng),
                    new GeoPoint(midLat, midLng),
                    new GeoPoint(midLat, endLng),
                    new GeoPoint(endLat, endLng)
            );
        }

        return List.of(
                new GeoPoint(startLat, startLng),
                new GeoPoint(midLat, startLng),
                new GeoPoint(midLat, midLng),
                new GeoPoint(endLat, midLng),
                new GeoPoint(endLat, endLng)
        );
    }

    private static double snapToGrid(double coordinate) {
        return Math.round(coordinate / STREET_GRID_DEGREES) * STREET_GRID_DEGREES;
    }
}
