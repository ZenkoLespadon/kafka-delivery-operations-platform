import { ChangeDetectionStrategy, Component, computed, input, signal } from "@angular/core";
import type { DeliveryAlert, KafkaActivity } from "../types/driver";

@Component({
    selector: "delivery-kafka-panel",
    templateUrl: "./kafka-panel.component.html",
    changeDetection: ChangeDetectionStrategy.OnPush
})
export class KafkaPanelComponent {
    readonly activity = input.required<KafkaActivity | null>();
    readonly alerts = input.required<DeliveryAlert[]>();
    protected readonly collapsed = signal(false);
    protected readonly recentAlerts = computed(() => this.alerts().slice(0, 4));
}
