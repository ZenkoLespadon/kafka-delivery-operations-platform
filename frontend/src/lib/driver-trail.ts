import type { DriverLiveState, GeoPoint } from "../types/driver";

export type TrailPosition = GeoPoint & { sequenceNumber: number; eventTimestamp: string };
export type DriverTrail = { segments: [number, number][][] };
export const TRAIL_LIMIT = 1000;

export function activeTrailKey(driver: DriverLiveState): string | null {
    return driver.deliveryId && driver.deliveryStatus !== "DELIVERED"
        ? JSON.stringify([driver.simulationRunId, driver.deliveryId]) : null;
}

export function mergeTrail(history: TrailPosition[], live: TrailPosition[]): TrailPosition[] {
    const positions = new Map<number, TrailPosition>();
    for (const point of history) positions.set(point.sequenceNumber, point);
    for (const point of live) positions.set(point.sequenceNumber, point);
    return [...positions.values()].sort((a, b) => a.sequenceNumber - b.sequenceNumber).slice(-TRAIL_LIMIT);
}

export function trailSegments(positions: TrailPosition[]): DriverTrail {
    const segments: DriverTrail["segments"] = [];
    let segment: [number, number][] = [];
    let previous: TrailPosition | undefined;
    for (const point of positions) {
        if (previous && !continuousPosition(previous, point)) {
            if (segment.length > 1) segments.push(segment);
            segment = [];
        }
        if (!segment.length || previous?.lat !== point.lat || previous?.lng !== point.lng) {
            segment.push([point.lat, point.lng]);
        }
        previous = point;
    }
    if (segment.length > 1) segments.push(segment);
    return { segments };
}

function continuousPosition(old: TrailPosition, next: TrailPosition): boolean {
    const elapsed = Date.parse(next.eventTimestamp) - Date.parse(old.eventTimestamp);
    if (next.sequenceNumber !== old.sequenceNumber + 1 || !(elapsed > 0 && elapsed <= 10_000)) return false;

    // Local distance in metres; allow 100 km/h plus 10 m of GPS jitter.
    const north = (next.lat - old.lat) * 111_320;
    const east = (next.lng - old.lng) * 111_320 * Math.cos(old.lat * Math.PI / 180);
    return Math.hypot(north, east) <= 10 + elapsed / 36;
}
