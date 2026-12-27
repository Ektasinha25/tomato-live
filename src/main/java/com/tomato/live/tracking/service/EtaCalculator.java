package com.tomato.live.tracking.service;

import com.tomato.live.common.geo.GeoMath;
import com.tomato.live.common.geo.GeoPoint;
import com.tomato.live.order.enums.OrderStatus;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * ETA = "how long until the food arrives?"
 *
 *   time = distance still to travel / average speed
 *
 * What counts as "still to travel" depends on how far the order has got:
 *
 *   READY      the rider is heading to the restaurant, THEN to the customer:
 *                 rider -> restaurant  +  restaurant -> customer
 *   PICKED_UP  food is on the bike:       rider -> customer
 *   DELIVERED  nothing left:              0
 *   others     no rider yet, so no ETA:   null
 *
 * Distances are straight lines (not roads) and the speed is one average
 * number (default 20 km/h, a delivery bike in city traffic). That is simple
 * and gives a sensible, steadily shrinking ETA as the rider moves closer.
 */
@Component
public class EtaCalculator {

    /** How far, and how many seconds. */
    public record Eta(double distanceKm, long seconds) {}

    private final double speedKmh;

    public EtaCalculator(@Value("${app.tracking.speed-kmh:20}") double speedKmh) {
        this.speedKmh = speedKmh;
    }

    /**
     * @param rider    where the rider is now
     * @param pickup   the restaurant (only needed while status is READY)
     * @param delivery the customer's address
     * @return the ETA, or null when there is nothing sensible to say
     */
    public Eta calculate(OrderStatus status, GeoPoint rider, GeoPoint pickup, GeoPoint delivery) {

        if (status == OrderStatus.DELIVERED) {
            return new Eta(0, 0);
        }
        if (rider == null) {
            return null;
        }

        double km;
        if (status == OrderStatus.READY && pickup != null) {
            km = GeoMath.distanceKm(rider, pickup) + GeoMath.distanceKm(pickup, delivery);
        } else if (status == OrderStatus.PICKED_UP) {
            km = GeoMath.distanceKm(rider, delivery);
        } else {
            return null;
        }

        long seconds = Math.round(km / speedKmh * 3600);
        return new Eta(Math.round(km * 100) / 100.0, seconds);
    }
}
