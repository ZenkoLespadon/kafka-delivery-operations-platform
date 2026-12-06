package com.github.zenkolespadon.delivery.kafka;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InternalActivityController {
    private final KafkaActivityService activity;

    public InternalActivityController(KafkaActivityService activity) {
        this.activity = activity;
    }

    @GetMapping("/internal/kafka/activity")
    public KafkaActivitySnapshot snapshot() {
        return activity.snapshot();
    }
}
