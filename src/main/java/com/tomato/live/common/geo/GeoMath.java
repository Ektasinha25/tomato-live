package com.tomato.live.common.geo;

/** Small map calculations. No Spring, no database: just maths, so it is easy to test. */
public final class GeoMath {

    private static final double EARTH_RADIUS_KM = 6371.0088;

    private GeoMath() {
    }

    /**
     * Straight-line distance over the Earth's surface between two points
     * (the "haversine" formula), in kilometres.
     *
     * Redis does the same maths inside GEOSEARCH for "who is near?". We need
     * it in Java too, to turn a rider's position into a distance for the ETA.
     */
    public static double distanceKm(GeoPoint a, GeoPoint b) {

        double lat1 = Math.toRadians(a.lat());
        double lat2 = Math.toRadians(b.lat());
        double dLat = lat2 - lat1;
        double dLng = Math.toRadians(b.lng() - a.lng());

        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                 + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);

        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(h));
    }
}
