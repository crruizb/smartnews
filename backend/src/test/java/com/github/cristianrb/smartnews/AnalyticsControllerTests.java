package com.github.cristianrb.smartnews;

import com.github.cristianrb.smartnews.rest.AnalyticsController;
import com.github.cristianrb.smartnews.service.analytics.AnalyticsRecorder.Event;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

class AnalyticsControllerTests {
    private final AnalyticsController api = new AnalyticsController(null, null, "admin@example.org", "test-secret");

    @Test
    void accessRequiresAllowListAndNonDefaultSecret() {
        assertThat(api.access(() -> "ADMIN@example.org")).isTrue();
        assertThat(api.access(null)).isFalse();
        assertThat(new AnalyticsController(null, null, "", "test").access(() -> "reader")).isFalse();
        assertThat(new AnalyticsController(null, null, "reader", "123456789012345678901234567890ab")
                .access(() -> "reader")).isFalse();
        assertThatThrownBy(() -> api.report(() -> "reader", Instant.EPOCH, Instant.now()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
    }

    @Test
    void rejectsForgedVotesAndOversizedIntervals() {
        assertThatThrownBy(() -> api.events(() -> "reader", List.of(new Event(UUID.randomUUID(), 1, "vote"))))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        assertThatThrownBy(() -> api.report(() -> "admin@example.org", Instant.EPOCH, Instant.now()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }
}
