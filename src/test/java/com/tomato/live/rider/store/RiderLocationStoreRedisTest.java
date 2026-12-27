package com.tomato.live.rider.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Tests the REAL Redis commands (GEOADD, GEOSEARCH, ZADD ...) with a fake clock,
 * so "61 seconds later" takes no time.
 *
 * It only runs when the environment variable TEST_REDIS_PORT is set. It
 * deletes ONLY the two keys used for rider locations (riders:geo and
 * riders:last_seen) - nothing else in Redis is touched. Example (PowerShell,
 * using the Redis from docker-compose):
 *
 *   $env:TEST_REDIS_PORT = "6379"
 *   ./mvnw test -Dtest=RiderLocationStoreRedisTest
 *
 * Without the variable the test is skipped, so a normal build never needs Redis.
 */
@EnabledIfEnvironmentVariable(named = "TEST_REDIS_PORT", matches = "\\d+")
class RiderLocationStoreRedisTest {

    // Pune city centre, and two points about 1 km and 5 km from it
    private static final double LAT = 18.5204, LNG = 73.8567;

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private FakeClock clock;
    private RiderLocationStore store;

    /** A clock we can push forward by hand. */
    static class FakeClock extends Clock {
        private Instant now = Instant.parse("2026-12-27T10:00:00Z");
        void advance(Duration d) { now = now.plus(d); }
        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }

    @BeforeEach
    void connect() {
        factory = new LettuceConnectionFactory("localhost", Integer.parseInt(System.getenv("TEST_REDIS_PORT")));
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        clock = new FakeClock();
        store = new RiderLocationStore(redis, clock);
        redis.delete(List.of(RiderLocationStore.GEO_KEY, RiderLocationStore.LAST_SEEN_KEY));
    }

    @AfterEach
    void disconnect() {
        redis.delete(List.of(RiderLocationStore.GEO_KEY, RiderLocationStore.LAST_SEEN_KEY));
        factory.destroy();
    }

    @Test
    void aPingIsStoredAndReadBack() {
        store.save(1, LAT, LNG);

        RiderLocation r = store.find(1).orElseThrow();
        assertEquals(LAT, r.lat(), 0.00001);
        assertEquals(LNG, r.lng(), 0.00001);
        assertTrue(r.online());
        assertEquals(clock.instant(), r.lastSeen());
    }

    @Test
    void aRiderWhoNeverPingedIsUnknown() {
        assertEquals(Optional.empty(), store.find(99));
        assertFalse(store.isOnline(99));
    }

    @Test
    void theNewestPingWinsAndNoDuplicatesPileUp() {
        for (int i = 0; i < 200; i++) {
            store.save(1, LAT + i * 0.0001, LNG);       // 200 pings, rider moving north
        }

        assertEquals(LAT + 199 * 0.0001, store.find(1).orElseThrow().lat(), 0.00001);
        assertEquals(1, redis.opsForZSet().zCard(RiderLocationStore.LAST_SEEN_KEY));   // still ONE entry
        assertEquals(1, redis.opsForZSet().zCard(RiderLocationStore.GEO_KEY));
    }

    @Test
    void aRiderIsOnlineFor60SecondsAndOfflineAfterThat() {
        store.save(1, LAT, LNG);

        clock.advance(Duration.ofSeconds(59));
        assertTrue(store.isOnline(1));

        clock.advance(Duration.ofSeconds(2));           // now 61 s since the ping
        assertFalse(store.isOnline(1));
        assertFalse(store.find(1).orElseThrow().online());   // position still known, flagged offline
    }

    @Test
    void aNewPingBringsAnOfflineRiderBack() {
        store.save(1, LAT, LNG);
        clock.advance(Duration.ofSeconds(120));
        assertFalse(store.isOnline(1));

        store.save(1, LAT, LNG);
        assertTrue(store.isOnline(1));
    }

    @Test
    void nearbyReturnsOnlineRidersInsideTheRadiusNearestFirst() {
        store.save(1, LAT + 0.009, LNG);      // about 1.0 km north
        store.save(2, LAT + 0.0018, LNG);     // about 0.2 km north
        store.save(3, LAT + 0.045, LNG);      // about 5.0 km north  (outside a 3 km radius)

        List<NearbyRider> near = store.findNearbyOnline(LAT, LNG, 3, 10);

        assertEquals(List.of(2L, 1L), near.stream().map(NearbyRider::riderId).toList());   // nearest first
        assertEquals(0.2, near.get(0).distanceKm(), 0.05);
        assertEquals(1.0, near.get(1).distanceKm(), 0.05);
    }

    @Test
    void nearbyNeverReturnsAnOfflineRiderEvenBeforeTheCleanupRuns() {
        store.save(1, LAT + 0.009, LNG);
        clock.advance(Duration.ofSeconds(50));
        store.save(2, LAT + 0.0018, LNG);     // pinged 50 s after rider 1
        clock.advance(Duration.ofSeconds(20)); // rider 1 silent 70 s, rider 2 silent 20 s

        List<NearbyRider> near = store.findNearbyOnline(LAT, LNG, 3, 10);

        assertEquals(List.of(2L), near.stream().map(NearbyRider::riderId).toList());
    }

    @Test
    void nearbyStopsAtMaxResults() {
        for (int id = 1; id <= 5; id++) {
            store.save(id, LAT + id * 0.001, LNG);
        }

        List<NearbyRider> near = store.findNearbyOnline(LAT, LNG, 3, 2);

        assertEquals(List.of(1L, 2L), near.stream().map(NearbyRider::riderId).toList());
    }

    @Test
    void theCleanupForgetsOnlyRidersSilentForMoreThan60Seconds() {
        store.save(1, LAT, LNG);
        clock.advance(Duration.ofSeconds(50));
        store.save(2, LAT, LNG);
        clock.advance(Duration.ofSeconds(20));      // rider 1: 70 s silent, rider 2: 20 s

        int removed = store.removeOfflineRiders();

        assertEquals(1, removed);
        assertEquals(Optional.empty(), store.find(1));       // gone completely
        assertTrue(store.find(2).isPresent());               // still there
        assertEquals(1, redis.opsForZSet().zCard(RiderLocationStore.GEO_KEY));
    }
}
