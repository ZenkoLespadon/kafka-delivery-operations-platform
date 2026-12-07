import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, afterNextRender, effect, inject, input, signal, viewChild } from "@angular/core";
import L from "leaflet";
import { getDriverColor } from "../lib/driverColor";
import { formatDelay, formatEta, formatPoint, formatTime, getDelayLevel } from "../lib/driver-display";
import type { DriverLiveState, GeoPoint } from "../types/driver";
import type { DriverTrail } from "../lib/driver-trail";

const CENTER: L.LatLngTuple = [43.6045, 1.4440];
const BASE_ZOOM = 12;

type DriverLayers = {
    marker: L.CircleMarker;
    route: L.Polyline;
    trail: L.Polyline;
    pickup: L.Marker;
    dropoff: L.CircleMarker;
};

@Component({
    selector: "delivery-driver-map",
    template: '<div #map class="driver-map"></div>',
    styles: [":host { display: block; height: 100%; }"],
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class DriverMapComponent {
    readonly drivers = input.required<DriverLiveState[]>();
    readonly trails = input.required<Record<string, DriverTrail>>();
    readonly selected = input<DriverLiveState | null>(null);

    private readonly container = viewChild.required<ElementRef<HTMLDivElement>>("map");
    private readonly map = signal<L.Map | null>(null);
    private readonly layers = new Map<string, DriverLayers>();
    private lastFocus: DriverLiveState | null = null;

    constructor() {
        const destroyRef = inject(DestroyRef);
        afterNextRender(() => {
            const element = this.container().nativeElement;
            const map = L.map(element).setView(CENTER, BASE_ZOOM);
            L.tileLayer("https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png", {
                attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a>'
            }).addTo(map);
            const observer = new ResizeObserver(() => map.invalidateSize());
            observer.observe(element);
            destroyRef.onDestroy(() => {
                observer.disconnect();
                map.remove();
            });
            this.map.set(map);
        });

        effect(() => {
            const map = this.map();
            if (!map) return;

            const drivers = this.drivers();
            const trails = this.trails();
            const selected = this.selected();
            const visible = new Set(drivers.map((driver) => driver.driverId));
            for (const [id, layers] of this.layers) {
                if (!visible.has(id)) {
                    Object.values(layers).forEach((layer) => layer.remove());
                    this.layers.delete(id);
                }
            }
            for (const driver of drivers) {
                this.updateDriver(map, driver, trails[driver.driverId], selected?.driverId === driver.driverId);
            }
            this.updateFocus(map, selected);
        });
    }

    private updateDriver(map: L.Map, driver: DriverLiveState, trail: DriverTrail | undefined, selected: boolean): void {
        const position = toLatLng(driver);
        const color = getDriverColor(driver.driverId);
        const layers = this.layers.get(driver.driverId) ?? this.createLayers(map, driver);
        const delay = getDelayLevel(driver.delaySeconds);
        const border = delay === "danger" ? "#ef4444" : delay === "warning" ? "#facc15" : "#f8fafc";
        const route = driver.deliveryId ? driver.routeGeometry : [];
        const active = route.length > 1;
        const trailSegments = trail?.segments ?? [];

        layers.marker.setLatLng(position).setRadius(selected ? 12 : 8).setStyle({
            color: border, weight: selected ? 4 : 2, fillColor: color, fillOpacity: 1
        });
        layers.route.setLatLngs(route.map(toLatLng)).setStyle({
            color, weight: selected ? 6 : 3, opacity: selected ? 0.85 : 0.55
        });
        layers.trail.setLatLngs(trailSegments).setStyle({
            color, weight: selected ? 7 : 4, opacity: selected ? 0.95 : 0.82
        });
        showLayer(map, layers.route, active);
        showLayer(map, layers.trail, trailSegments.length > 0);
        showLayer(map, layers.pickup, active && !!driver.pickup);
        showLayer(map, layers.dropoff, active && !!driver.dropoff);
        if (driver.pickup) {
            layers.pickup.setLatLng(toLatLng(driver.pickup));
            if (layers.pickup.isPopupOpen()) layers.pickup.getPopup()?.update();
        }
        if (driver.dropoff) {
            layers.dropoff.setLatLng(toLatLng(driver.dropoff)).setStyle({ color, fillColor: color });
        }
        if (layers.marker.isPopupOpen()) layers.marker.getPopup()?.update();
        if (selected) layers.marker.bringToFront();
    }

    private createLayers(map: L.Map, driver: DriverLiveState): DriverLayers {
        const position = toLatLng(driver);
        const marker = L.circleMarker(position).addTo(map);
        const pickup = L.marker(position, {
            icon: L.divIcon({ className: "pickup-cross", html: "&times;", iconSize: [18, 18], iconAnchor: [9, 9] })
        });
        const driverId = driver.driverId;
        marker.bindPopup(() => driverPopup(this.drivers().find((item) => item.driverId === driverId) ?? driver));
        pickup.bindPopup(() => pickupPopup(this.drivers().find((item) => item.driverId === driverId) ?? driver));
        const layers = {
            marker, pickup,
            route: L.polyline([], { interactive: false }),
            trail: L.polyline([], { interactive: false }),
            dropoff: L.circleMarker(position, { radius: 5, fillOpacity: 0.16, weight: 2 })
        };
        this.layers.set(driverId, layers);
        return layers;
    }

    private updateFocus(map: L.Map, selected: DriverLiveState | null): void {
        if (selected) {
            if (selected.driverId !== this.lastFocus?.driverId) {
                map.flyTo(toLatLng(selected), Math.max(map.getZoom(), 15), { duration: 0.65 });
            } else if (selected.lat !== this.lastFocus.lat || selected.lng !== this.lastFocus.lng) {
                map.panTo(toLatLng(selected), { duration: 0.45 });
            }
        } else if (this.lastFocus) {
            map.flyTo(CENTER, BASE_ZOOM, { duration: 0.65 });
        }
        this.lastFocus = selected;
    }
}

function toLatLng(point: GeoPoint): L.LatLngTuple {
    return [point.lat, point.lng];
}

function showLayer(map: L.Map, layer: L.Layer, visible: boolean): void {
    if (visible && !map.hasLayer(layer)) layer.addTo(map);
    if (!visible && map.hasLayer(layer)) layer.remove();
}

function pickupPopup(driver: DriverLiveState): HTMLElement {
    return popup("Pickup", [driver.deliveryId ?? "none", formatPoint(driver.pickup)]);
}

function driverPopup(driver: DriverLiveState): HTMLElement {
    return popup(driver.driverId, [
        `Status: ${driver.status}`,
        `Parcel: ${driver.parcelId ?? "none"}`,
        `Parcel status: ${driver.parcelStatus ?? "none"}`,
        `Delivery: ${driver.deliveryId ?? "none"}`,
        `Delivery status: ${driver.deliveryStatus ?? "none"}`,
        `Projected delay: ${formatDelay(driver.delaySeconds)}`,
        `Initial estimate: ${formatEta(driver.initialEtaSeconds)}`,
        `Remaining time: ${formatEta(driver.currentEtaSeconds)}`,
        `Progress: ${driver.progressPercent.toFixed(1)}%`,
        `Speed: ${driver.speedKmh.toFixed(1)} km/h`,
        formatTime(driver.eventTimestamp)
    ]);
}

function popup(title: string, lines: string[]): HTMLElement {
    const container = document.createElement("div");
    container.className = "popup";
    const heading = document.createElement("strong");
    heading.textContent = title;
    container.append(heading);
    for (const line of lines) {
        const row = document.createElement("span");
        row.textContent = line;
        container.append(row);
    }
    return container;
}
