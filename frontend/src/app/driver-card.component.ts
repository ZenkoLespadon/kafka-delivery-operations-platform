import { ChangeDetectionStrategy, Component, computed, input, output } from "@angular/core";
import { getDriverColor, getReadableDriverIndex } from "../lib/driverColor";
import { formatDelay, formatEta, formatPoint, formatTime, getDelayLevel } from "../lib/driver-display";
import type { DriverLiveState } from "../types/driver";

@Component({
    selector: "delivery-driver-card",
    templateUrl: "./driver-card.component.html",
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class DriverCardComponent {
    readonly driver = input.required<DriverLiveState>();
    readonly selected = input.required<boolean>();
    readonly toggle = output<void>();
    protected readonly color = computed(() => getDriverColor(this.driver().driverId));
    protected readonly index = computed(() => getReadableDriverIndex(this.driver().driverId));
    protected readonly delay = computed(() => getDelayLevel(this.driver().delaySeconds));
    protected readonly formatEta = formatEta;
    protected readonly formatDelay = formatDelay;
    protected readonly formatPoint = formatPoint;
    protected readonly formatTime = formatTime;
}
