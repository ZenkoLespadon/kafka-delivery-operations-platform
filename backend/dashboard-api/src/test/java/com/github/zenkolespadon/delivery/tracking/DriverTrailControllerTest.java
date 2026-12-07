package com.github.zenkolespadon.delivery.tracking;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DriverTrailControllerTest {
    private MockRestServiceServer tracker;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var live = mock(DriverLiveStateService.class);
        var current = mock(DriverLiveState.class);
        when(live.findByDriverId("driver")).thenReturn(current);
        when(current.simulationRunId()).thenReturn("run");
        when(current.deliveryId()).thenReturn("current");
        when(current.sequenceNumber()).thenReturn(30L);
        var client = RestClient.builder();
        tracker = MockRestServiceServer.bindTo(client).build();
        // The controller configures its own transport in production.
        var builder = mock(RestClient.Builder.class, org.mockito.Mockito.RETURNS_SELF);
        when(builder.baseUrl("http://tracker")).thenAnswer(invocation -> {
            client.baseUrl("http://tracker");
            return builder;
        });
        when(builder.build()).thenAnswer(invocation -> client.build());
        mvc = MockMvcBuilders.standaloneSetup(new DriverTrailController(builder, "http://tracker", live)).build();
    }

    @Test
    void forwardsOnlyTheActiveDeliveryUpToItsLiveSequence() throws Exception {
        tracker.expect(requestTo("http://tracker/internal/drivers/driver/trail?runId=run&deliveryId=current&from=10&through=30"))
                .andRespond(withSuccess("""
                        [{"sequenceNumber":10,"eventTimestamp":"2026-07-01T10:00:00Z","lat":43.6,"lng":1.44}]
                        """, MediaType.APPLICATION_JSON));
        mvc.perform(get("/api/drivers/driver/trail?runId=run&deliveryId=current&from=10&through=40"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].sequenceNumber").value(10));
        tracker.verify();
    }

    @Test
    void rejectsPreviousDeliveryAndPreviousRunWithoutCallingTracking() throws Exception {
        mvc.perform(get("/api/drivers/driver/trail?runId=run&deliveryId=previous&through=20"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/drivers/driver/trail?runId=previous&deliveryId=current&through=20"))
                .andExpect(status().isNotFound());
        tracker.verify();
    }
}
