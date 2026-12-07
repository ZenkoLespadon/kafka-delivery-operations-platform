import assert from "node:assert/strict";
import test from "node:test";
import { activeTrailKey, mergeTrail, trailSegments } from "../src/lib/driver-trail.ts";

function point(sequenceNumber, lat = 43.6 + sequenceNumber * 0.0001, elapsed = sequenceNumber * 2000) {
    return { sequenceNumber, eventTimestamp: new Date(elapsed).toISOString(), lat, lng: 1.44 };
}

test("stored GPS reconnects the live trail without replacing its latest point", () => {
    const live = [point(1), point(4), point(5)];
    const recovered = mergeTrail([point(4, 43), point(3), point(2)], live);
    assert.deepEqual(recovered, [point(1), point(2), point(3), point(4), point(5)]);
    assert.equal(trailSegments(recovered).segments.length, 1);
});

test("ten minutes of missed browser updates are restored from stored samples", () => {
    const history = Array.from({ length: 299 }, (_, index) => point(index + 2));
    const recovered = mergeTrail(history, [point(1), point(301)]);
    const { segments } = trailSegments(recovered);
    assert.equal(segments.length, 1);
    assert.equal(segments[0].length, 301);
});

test("unrecoverable sequence gaps, pauses and position jumps never draw a straight bridge", () => {
    for (const [left, right] of [
        [[point(1), point(2)], [point(10), point(11)]],
        [[point(1), point(2)], [point(3, undefined, 600_000), point(4, undefined, 602_000)]],
        [[point(1), point(2)], [point(3, 43.65), point(4, 43.6501)]]
    ]) {
        assert.deepEqual(trailSegments([...left, ...right]).segments,
            [left, right].map(segment => segment.map(({ lat, lng }) => [lat, lng])));
    }
});

test("a new delivery or simulation is a different trail and a completed delivery is inactive", () => {
    const driver = { simulationRunId: "run", deliveryId: "delivery", deliveryStatus: "IN_TRANSIT" };
    const key = activeTrailKey(driver);
    assert.notEqual(activeTrailKey({ ...driver, deliveryId: "next" }), key);
    assert.notEqual(activeTrailKey({ ...driver, simulationRunId: "next" }), key);
    assert.equal(activeTrailKey({ ...driver, deliveryStatus: "DELIVERED" }), null);
});
