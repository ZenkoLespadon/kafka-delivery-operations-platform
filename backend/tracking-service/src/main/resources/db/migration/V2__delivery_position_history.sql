CREATE INDEX driver_positions_delivery_sequence_idx
    ON driver_positions (driver_id, simulation_run_id, delivery_id, sequence_number DESC)
    WHERE delivery_id IS NOT NULL;
