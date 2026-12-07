import { HttpClient } from "@angular/common/http";
import { DestroyRef, Injectable, inject, signal } from "@angular/core";
import { Client } from "@stomp/stompjs";
import { Subscription } from "rxjs";
import { TRAIL_LIMIT, activeTrailKey, mergeTrail, trailSegments } from "../lib/driver-trail";
import type { DriverTrail, TrailPosition } from "../lib/driver-trail";
import type { DeliveryAlert, DriverLiveState, KafkaActivity } from "../types/driver";

type ActiveTrail = {
    key: string;
    positions: TrailPosition[];
    neededFrom?: number;
    request?: Subscription;
    retryAt?: number;
};

@Injectable()
export class DashboardDataService {
    private readonly http = inject(HttpClient);
    private readonly driverState = signal<DriverLiveState[]>([]);
    private readonly trailState = signal<Record<string, DriverTrail>>({});
    private readonly activityState = signal<KafkaActivity | null>(null);
    private readonly alertState = signal<DeliveryAlert[]>([]);
    private readonly connectionState = signal(false);
    private readonly lastUpdateState = signal<string | null>(null);
    private snapshotRequests = new Subscription();
    private readonly activeTrails = new Map<string, ActiveTrail>();
    private readonly revisions = { drivers: 0, activity: 0, alerts: 0 };

    readonly drivers = this.driverState.asReadonly();
    readonly trails = this.trailState.asReadonly();
    readonly activity = this.activityState.asReadonly();
    readonly alerts = this.alertState.asReadonly();
    readonly connected = this.connectionState.asReadonly();
    readonly lastUpdate = this.lastUpdateState.asReadonly();

    constructor() {
        const endpoint = new URL("/ws", window.location.href);
        endpoint.protocol = endpoint.protocol === "https:" ? "wss:" : "ws:";
        const client = new Client({
            brokerURL: endpoint.href,
            connectionTimeout: 10000,
            reconnectDelay: 2000,
            onConnect: () => {
                this.connectionState.set(true);
                client.subscribe("/topic/drivers/live", ({ body }) =>
                    this.acceptLive<DriverLiveState[]>("drivers", body, this.updateDrivers));
                client.subscribe("/topic/kafka/activity", ({ body }) =>
                    this.acceptLive<KafkaActivity>("activity", body, this.activityState.set));
                client.subscribe("/topic/kafka/alerts", ({ body }) =>
                    this.acceptLive<DeliveryAlert[]>("alerts", body, this.alertState.set));
                this.loadSnapshots();
            },
            onDisconnect: () => this.connectionState.set(false),
            onStompError: () => this.connectionState.set(false),
            onWebSocketClose: () => this.connectionState.set(false)
        });

        const resume = () => {
            if (document.visibilityState === "visible") this.loadSnapshots();
        };
        document.addEventListener("visibilitychange", resume);
        inject(DestroyRef).onDestroy(() => {
            document.removeEventListener("visibilitychange", resume);
            this.snapshotRequests.unsubscribe();
            for (const trail of this.activeTrails.values()) trail.request?.unsubscribe();
            void client.deactivate();
        });
        this.loadSnapshots();
        client.activate();
    }

    private loadSnapshots(): void {
        this.snapshotRequests.unsubscribe();
        this.snapshotRequests = new Subscription();
        this.loadSnapshot<DriverLiveState[]>("drivers", "/api/drivers/live", this.updateDrivers);
        this.loadSnapshot<KafkaActivity>("activity", "/api/kafka/activity", this.activityState.set);
        this.loadSnapshot<DeliveryAlert[]>("alerts", "/api/alerts/active", this.alertState.set);
    }

    private loadSnapshot<T>(channel: keyof typeof this.revisions, url: string, apply: (data: T) => void): void {
        const revision = this.revisions[channel];
        this.snapshotRequests.add(this.http.get<T>(url).subscribe({
            next: (data) => {
                if (revision === this.revisions[channel]) {
                    apply(data);
                }
            },
            error: (error) => console.warn("Unable to load dashboard snapshot", url, error)
        }));
    }

    private acceptLive<T>(channel: keyof typeof this.revisions, body: string, apply: (data: T) => void): void {
        try {
            const data = JSON.parse(body) as T;
            apply(data);
            this.revisions[channel]++;
        } catch (error) {
            console.warn("Unable to apply dashboard update", channel, error);
        }
    }

    private readonly updateDrivers = (drivers: DriverLiveState[]): void => {
        const previous = new Map(this.drivers().map((driver) => [driver.driverId, driver]));
        const current = drivers.map((driver) => {
            const old = previous.get(driver.driverId);
            if (!old || old.simulationRunId !== driver.simulationRunId) return driver;
            return old.sequenceNumber > driver.sequenceNumber
                || Date.parse(old.eventTimestamp) > Date.parse(driver.eventTimestamp) ? old : driver;
        });

        const activeDrivers = new Set<string>();
        for (const driver of current) {
            const key = activeTrailKey(driver);
            if (key === null) continue;
            activeDrivers.add(driver.driverId);
            let trail = this.activeTrails.get(driver.driverId);
            if (trail?.key !== key) {
                trail?.request?.unsubscribe();
                trail = { key, positions: [], neededFrom: 0 };
                this.activeTrails.set(driver.driverId, trail);
            }
            const last = trail.positions.at(-1);
            const { sequenceNumber, eventTimestamp, lat, lng } = driver;
            if (!last || sequenceNumber > last.sequenceNumber) {
                if (last && sequenceNumber > last.sequenceNumber + 1) {
                    trail.neededFrom = Math.min(trail.neededFrom ?? Infinity, last.sequenceNumber + 1);
                }
                trail.positions.push({ sequenceNumber, eventTimestamp, lat, lng });
                if (trail.positions.length > TRAIL_LIMIT) trail.positions.shift();
            }
        }
        for (const [id, trail] of this.activeTrails) {
            if (activeDrivers.has(id)) continue;
            trail.request?.unsubscribe();
            this.activeTrails.delete(id);
        }
        this.driverState.set(current);
        this.publishTrails();
        for (const driver of current) {
            const trail = this.activeTrails.get(driver.driverId);
            if (trail) this.loadTrail(driver, trail);
        }
        this.lastUpdateState.set(new Date().toLocaleTimeString());
    };

    private loadTrail(driver: DriverLiveState, trail: ActiveTrail): void {
        const from = trail.neededFrom;
        if (from === undefined || trail.request || Date.now() < (trail.retryAt ?? 0)
                || !driver.simulationRunId || !driver.deliveryId) return;
        trail.neededFrom = undefined;
        const request = new Subscription();
        trail.request = request;
        request.add(this.http.get<TrailPosition[]>(`/api/drivers/${encodeURIComponent(driver.driverId)}/trail`, {
            params: { runId: driver.simulationRunId, deliveryId: driver.deliveryId, from, through: driver.sequenceNumber }
        }).subscribe({
            next: (history) => {
                if (this.activeTrails.get(driver.driverId) !== trail) return;
                trail.positions = mergeTrail(history, trail.positions);
                this.publishTrails();
            },
            error: () => {
                trail.request = undefined;
                trail.neededFrom = Math.min(trail.neededFrom ?? Infinity, from);
                trail.retryAt = Date.now() + 5000;
            },
            complete: () => { trail.request = undefined; }
        }));
    }

    private publishTrails(): void {
        this.trailState.set(Object.fromEntries(Array.from(this.activeTrails, ([id, trail]) =>
            [id, trailSegments(trail.positions)])));
    }
}
