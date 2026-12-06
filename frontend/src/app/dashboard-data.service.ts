import { HttpClient } from "@angular/common/http";
import { DestroyRef, Injectable, inject, signal } from "@angular/core";
import { Client } from "@stomp/stompjs";
import { Subscription } from "rxjs";
import type { DeliveryAlert, DriverLiveState, KafkaActivity } from "../types/driver";

export type DriverTrail = {
    deliveryId: string;
    points: [number, number][];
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

        inject(DestroyRef).onDestroy(() => {
            this.snapshotRequests.unsubscribe();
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

        const previousTrails = this.trails();
        const trails: Record<string, DriverTrail> = {};
        for (const driver of current) {
            if (!driver.deliveryId || driver.deliveryStatus === "DELIVERED") {
                continue;
            }
            const previousTrail = previousTrails[driver.driverId];
            const points = previousTrail?.deliveryId === driver.deliveryId ? previousTrail.points : [];
            const last = points.at(-1);
            const position: [number, number] = [driver.lat, driver.lng];
            trails[driver.driverId] = {
                deliveryId: driver.deliveryId,
                points: last?.[0] === driver.lat && last[1] === driver.lng
                    ? points
                    : [...points, position].slice(-80)
            };
        }
        this.driverState.set(current);
        this.trailState.set(trails);
        this.lastUpdateState.set(new Date().toLocaleTimeString());
    };
}
