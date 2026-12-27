package com.tomato.live.rider.store;

import org.springframework.data.geo.Distance;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoSearchCommandArgs;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The ONLY class that talks to Redis about rider locations.
 *
 * We keep two things in Redis for every rider:
 *
 *   1. riders:geo        a GEO set      -> rider id  =>  (longitude, latitude)
 *                        Redis can answer "who is within 3 km of this point?"
 *                        quickly, nearest first.
 *   2. riders:last_seen  a sorted set   -> rider id  =>  time of the last ping
 *                        (milliseconds since 1970). This is how we know a rider
 *                        has gone silent.
 *
 * A rider is ONLINE if their last ping was less than 60 seconds ago.
 * Everything else about a rider (name, capacity ...) stays in PostgreSQL.
 */
@Component
public class RiderLocationStore {

    static final String GEO_KEY = "riders:geo";
    static final String LAST_SEEN_KEY = "riders:last_seen";

    /** Silent for this long => offline (contest rule: 60 seconds). */
    public static final Duration OFFLINE_AFTER = Duration.ofSeconds(60);

    private final StringRedisTemplate redis;
    private final Clock clock;     // a Clock (instead of "now") lets tests move time forward

    public RiderLocationStore(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    // ------------------------------------------------------------------
    // WRITE: one rider pings their position   (called every ~5 s per rider)
    // ------------------------------------------------------------------

    /** Remembers where the rider is, right now. Returns the time we saved. */
    public Instant save(long riderId, double lat, double lng) {
        String member = String.valueOf(riderId);
        long nowMillis = clock.millis();

        // Two small Redis commands. Writing the same rider again simply
        // overwrites the old values, so the data never grows: one entry per
        // rider, however many pings arrive.
        //
        // (We tried a "pipeline" to send both in one go, but with the Lettuce
        //  driver that opens a NEW connection for every call, which collapsed
        //  under 25 parallel riders. Plain commands share ONE connection that
        //  Lettuce already pipelines for us - faster, and simpler to read.)
        redis.opsForGeo().add(GEO_KEY, new Point(lng, lat), member);     // Redis wants longitude first!
        redis.opsForZSet().add(LAST_SEEN_KEY, member, nowMillis);

        return Instant.ofEpochMilli(nowMillis);
    }

    // ------------------------------------------------------------------
    // READ: where is this one rider?
    // ------------------------------------------------------------------

    public Optional<RiderLocation> find(long riderId) {
        String member = String.valueOf(riderId);

        List<Point> points = redis.opsForGeo().position(GEO_KEY, member);
        Double lastSeen = redis.opsForZSet().score(LAST_SEEN_KEY, member);

        if (points == null || points.isEmpty() || points.get(0) == null || lastSeen == null) {
            return Optional.empty();           // this rider has never pinged (or was cleaned up)
        }

        Point p = points.get(0);               // x = longitude, y = latitude
        return Optional.of(new RiderLocation(
                riderId,
                round(p.getY()),
                round(p.getX()),
                Instant.ofEpochMilli(lastSeen.longValue()),
                isRecent(lastSeen)));
    }

    public boolean isOnline(long riderId) {
        Double lastSeen = redis.opsForZSet().score(LAST_SEEN_KEY, String.valueOf(riderId));
        return lastSeen != null && isRecent(lastSeen);
    }

    // ------------------------------------------------------------------
    // READ: who is near this point?   (the dispatch milestone will call this)
    // ------------------------------------------------------------------

    /**
     * Online riders within radiusKm of the point, NEAREST FIRST, at most maxResults.
     */
    public List<NearbyRider> findNearbyOnline(double lat, double lng, double radiusKm, int maxResults) {

        // Step 1: Redis finds every rider in the circle, already sorted by distance.
        GeoResults<GeoLocation<String>> found = redis.opsForGeo().search(
                GEO_KEY,
                GeoReference.<String>fromCoordinate(lng, lat),
                new Distance(radiusKm, Metrics.KILOMETERS),
                GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().sortAscending());

        if (found == null || found.getContent().isEmpty()) {
            return List.of();
        }

        // Step 2: ask Redis for the last ping time of all of them in ONE command.
        List<GeoResult<GeoLocation<String>>> candidates = found.getContent();
        Object[] ids = candidates.stream().map(r -> r.getContent().getName()).toArray();
        List<Double> lastSeen = redis.opsForZSet().score(LAST_SEEN_KEY, ids);

        // Step 3: keep only riders who pinged in the last 60 s, stop at maxResults.
        List<NearbyRider> online = new ArrayList<>();
        for (int i = 0; i < candidates.size() && online.size() < maxResults; i++) {
            Double seen = lastSeen == null ? null : lastSeen.get(i);
            if (seen != null && isRecent(seen)) {
                GeoResult<GeoLocation<String>> r = candidates.get(i);
                online.add(new NearbyRider(
                        Long.parseLong(r.getContent().getName()),
                        round(r.getDistance().getValue())));
            }
        }
        return online;
    }

    // ------------------------------------------------------------------
    // CLEAN-UP: forget riders who have been silent for more than 60 s
    // ------------------------------------------------------------------

    /**
     * Removes offline riders so the data does not pile up. Called every few
     * seconds by OfflineRiderSweeper. Returns how many riders were removed.
     *
     * (Even without this, offline riders are never returned - the checks above
     * look at the last ping time. This is only tidying up.)
     */
    public int removeOfflineRiders() {
        long cutoff = clock.millis() - OFFLINE_AFTER.toMillis();

        Set<String> silent = redis.opsForZSet().rangeByScore(LAST_SEEN_KEY, 0, cutoff);
        if (silent == null || silent.isEmpty()) {
            return 0;
        }

        redis.opsForZSet().remove(LAST_SEEN_KEY, silent.toArray());
        redis.opsForGeo().remove(GEO_KEY, silent.toArray(new String[0]));
        return silent.size();
    }

    // ------------------------------------------------------------------
    // small helpers
    // ------------------------------------------------------------------

    /** true if a ping at this time (millis) still counts as "online" */
    private boolean isRecent(double lastSeenMillis) {
        return lastSeenMillis >= clock.millis() - OFFLINE_AFTER.toMillis();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** Redis stores coordinates to about 0.6 m; show 6 decimals (about 0.1 m). */
    private static double round(double value) {
        return Math.round(value * 1_000_000d) / 1_000_000d;
    }
}
