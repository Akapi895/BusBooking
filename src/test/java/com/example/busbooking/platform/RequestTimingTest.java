package com.example.busbooking.platform;

import com.example.busbooking.platform.api.RequestTiming;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RequestTimingTest {
    @Test
    void connectionTimeIsSeparateAndNoStateSurvivesTheRequest() {
        assertThat(RequestTiming.acquiringConnection()).isNull();
        RequestTiming.begin();
        RequestTiming.phase("principal");
        String phase = RequestTiming.acquiringConnection();
        RequestTiming.phase(phase);
        var stages = RequestTiming.finish();
        assertThat(stages).containsOnlyKeys("filters", "principal", "principal_pool");
        assertThat(stages.values()).allMatch(value -> value >= 0);
        assertThat(RequestTiming.acquiringConnection()).isNull();
        RequestTiming.begin();
        assertThat(RequestTiming.finish()).containsOnlyKeys("filters");
    }
}
