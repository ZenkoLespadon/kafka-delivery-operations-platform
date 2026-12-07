package com.github.zenkolespadon.delivery.tracking;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
class PositionHistoryController {
    private final PositionStore positions;

    PositionHistoryController(PositionStore positions) {
        this.positions = positions;
    }

    @GetMapping("/internal/drivers/{driverId}/trail")
    List<TrailPosition> trail(@PathVariable String driverId, @RequestParam String runId,
                              @RequestParam String deliveryId, @RequestParam long from, @RequestParam long through) {
        if (from < 0 || through < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return positions.trail(driverId, runId, deliveryId, from, through);
    }
}
