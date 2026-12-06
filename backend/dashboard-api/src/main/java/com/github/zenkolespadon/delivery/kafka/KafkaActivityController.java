package com.github.zenkolespadon.delivery.kafka;


import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/kafka")
public class KafkaActivityController {

    private final DashboardKafkaActivity kafkaActivityService;

    public KafkaActivityController(DashboardKafkaActivity kafkaActivityService) {
        this.kafkaActivityService = kafkaActivityService;
    }

    @GetMapping("/activity")
    public KafkaActivitySnapshot activity() {
        return kafkaActivityService.snapshot();
    }
}
