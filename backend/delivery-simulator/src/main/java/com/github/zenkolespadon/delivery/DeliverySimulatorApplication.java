package com.github.zenkolespadon.delivery;

import com.github.zenkolespadon.delivery.kafka.KafkaActivityService;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class DeliverySimulatorApplication {
    public static void main(String[] args) {
        SpringApplication.run(DeliverySimulatorApplication.class, args);
    }

    @Bean
    KafkaActivityService kafkaActivityService() {
        return new KafkaActivityService();
    }
}
