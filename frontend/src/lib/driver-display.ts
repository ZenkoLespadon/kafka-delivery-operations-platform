import type { GeoPoint } from "../types/driver";

export function getDelayLevel(seconds: number): "none" | "warning" | "danger" {
    return seconds > 300 ? "danger" : seconds > 0 ? "warning" : "none";
}

export function formatDelay(seconds: number): string {
    return `${Math.round(seconds / 60)} min`;
}

export function formatEta(seconds: number): string {
    return seconds ? formatDelay(seconds) : "none";
}

export function formatPoint(point: GeoPoint | null): string {
    return point ? `${point.lat.toFixed(5)}, ${point.lng.toFixed(5)}` : "none";
}

export function formatTime(timestamp: string): string {
    return new Date(timestamp).toLocaleTimeString();
}
