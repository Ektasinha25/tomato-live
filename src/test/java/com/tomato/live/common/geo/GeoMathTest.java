package com.tomato.live.common.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GeoMathTest {

    @Test
    void theSamePointIsZeroKmAway() {
        GeoPoint pune = new GeoPoint(18.5204, 73.8567);

        assertEquals(0.0, GeoMath.distanceKm(pune, pune), 1e-9);
    }

    @Test
    void puneToMumbaiIsAbout120Km() {
        double km = GeoMath.distanceKm(new GeoPoint(18.5204, 73.8567), new GeoPoint(19.0760, 72.8777));

        assertEquals(120, km, 3);          // the real straight-line distance is ~120 km
    }

    @Test
    void oneDegreeOfLatitudeIsAbout111Km() {
        double km = GeoMath.distanceKm(new GeoPoint(18.0, 73.0), new GeoPoint(19.0, 73.0));

        assertEquals(111.2, km, 0.3);
    }

    @Test
    void distanceIsTheSameBothWays() {
        GeoPoint a = new GeoPoint(18.52, 73.85);
        GeoPoint b = new GeoPoint(18.60, 73.95);

        assertEquals(GeoMath.distanceKm(a, b), GeoMath.distanceKm(b, a), 1e-9);
    }
}
