package com.tomato.live.tracking.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Tests the bookkeeping of open connections (who is watching which order). */
class TrackingHubTest {

    private final TrackingHub hub = new TrackingHub(30);

    @AfterEach
    void stop() {
        hub.shutdown();
    }

    @Test
    void nobodyIsWatchingAtFirst() {
        assertFalse(hub.hasAnyWatchers());
        assertFalse(hub.hasWatchers(42L));
    }

    @Test
    void aRegisteredConnectionIsWatchingItsOrderOnly() {
        hub.register(42L);

        assertTrue(hub.hasAnyWatchers());
        assertTrue(hub.hasWatchers(42L));
        assertFalse(hub.hasWatchers(43L));
    }

    @Test
    void severalPeopleCanWatchTheSameOrder() {
        SseEmitter first = hub.register(42L);
        SseEmitter second = hub.register(42L);

        hub.complete(42L, first);

        assertTrue(hub.hasWatchers(42L));          // the second one is still there
        hub.complete(42L, second);
        assertFalse(hub.hasWatchers(42L));
        assertFalse(hub.hasAnyWatchers());         // and nothing is left behind
    }

    @Test
    void completingAConnectionTwiceIsHarmless() {
        SseEmitter emitter = hub.register(42L);

        hub.complete(42L, emitter);
        hub.complete(42L, emitter);

        assertFalse(hub.hasWatchers(42L));
    }
}
