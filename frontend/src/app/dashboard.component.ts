import { ChangeDetectionStrategy, Component, computed, effect, inject, signal } from "@angular/core";
import { getDriverIndex } from "../lib/driverColor";
import { formatEta } from "../lib/driver-display";
import type { DriverLiveState } from "../types/driver";
import { DashboardDataService } from "./dashboard-data.service";
import { DriverCardComponent } from "./driver-card.component";
import { DriverMapComponent } from "./driver-map.component";
import { KafkaPanelComponent } from "./kafka-panel.component";

const SORT_OPTIONS = [
    { value: "index", label: "Driver index" },
    { value: "progress-desc", label: "Highest progress" },
    { value: "progress-asc", label: "Lowest progress" },
    { value: "delay-desc", label: "Projected delay" },
    { value: "speed-desc", label: "Speed" },
    { value: "status", label: "Status" },
    { value: "updated-desc", label: "Last update" }
] as const;

type SortMode = typeof SORT_OPTIONS[number]["value"];

@Component({
    selector: "delivery-dashboard",
    imports: [DriverMapComponent, DriverCardComponent, KafkaPanelComponent],
    providers: [DashboardDataService],
    templateUrl: "./dashboard.component.html",
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class DashboardComponent {
    protected readonly data = inject(DashboardDataService);
    protected readonly sortOptions = SORT_OPTIONS;
    protected readonly sortMode = signal<SortMode>("index");
    protected readonly selectedId = signal<string | null>(null);
    protected readonly formatEta = formatEta;

    protected readonly selectedDriver = computed(() =>
        this.data.drivers().find((driver) => driver.driverId === this.selectedId()) ?? null);

    protected readonly sortedDrivers = computed(() => {
        const selected = this.selectedId();
        const mode = this.sortMode();
        return [...this.data.drivers()].sort((a, b) =>
            Number(b.driverId === selected) - Number(a.driverId === selected)
            || compareDrivers(a, b, mode)
            || getDriverIndex(a.driverId) - getDriverIndex(b.driverId));
    });

    protected readonly operationStats = computed(() =>
        this.data.drivers().reduce<DriverLiveState | null>((latest, driver) =>
            !latest || Date.parse(driver.eventTimestamp) > Date.parse(latest.eventTimestamp) ? driver : latest, null));

    constructor() {
        effect(() => {
            if (this.selectedId() && !this.selectedDriver()) {
                this.selectedId.set(null);
            }
        });
    }

    protected changeSort(value: string): void {
        const option = SORT_OPTIONS.find((item) => item.value === value);
        if (option) this.sortMode.set(option.value);
    }

    protected toggleDriver(driverId: string): void {
        this.selectedId.update((current) => current === driverId ? null : driverId);
    }
}

function compareDrivers(a: DriverLiveState, b: DriverLiveState, mode: SortMode): number {
    switch (mode) {
        case "progress-desc": return b.progressPercent - a.progressPercent;
        case "progress-asc": return a.progressPercent - b.progressPercent;
        case "delay-desc": return b.delaySeconds - a.delaySeconds;
        case "speed-desc": return b.speedKmh - a.speedKmh;
        case "status": return a.status.localeCompare(b.status);
        case "updated-desc": return Date.parse(b.eventTimestamp) - Date.parse(a.eventTimestamp);
        case "index": return 0;
    }
}
