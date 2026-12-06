package com.github.zenkolespadon.delivery.simulator;


import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.simulation")
public record DeliverySimulationProperties(
        boolean enabled,
        int driverCount,
        long publishIntervalMs
) {
    public DeliverySimulationProperties {
        if (driverCount < 1 || publishIntervalMs < 1) {
            throw new IllegalArgumentException("Simulation driver count and publish interval must be positive");
        }
    }
}
