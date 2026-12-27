package com.tomato.live.rider.service;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.rider.dto.LocationResponse;
import com.tomato.live.rider.store.NearbyRider;
import com.tomato.live.rider.store.RiderLocationStore;
import com.tomato.live.tracking.service.TrackingService;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

/**
 * The rules around rider locations:
 *   - a rider may only send and read THEIR OWN location;
 *   - the numbers are checked;
 *   - the actual storing is done by RiderLocationStore (Redis).
 *
 * There is no @Transactional here on purpose: no PostgreSQL data is changed.
 */
@Service
public class RiderLocationService {

    static final double MAX_RADIUS_KM = 50;
    static final int MAX_RESULTS = 100;

    private final UserRepository userRepository;
    private final RiderLocationStore store;
    private final TrackingService trackingService;

    public RiderLocationService(
            UserRepository userRepository,
            RiderLocationStore store,
            TrackingService trackingService) {

        this.userRepository = userRepository;
        this.store = store;
        this.trackingService = trackingService;
    }

    // POST /api/riders/{id}/location
    public LocationResponse updateLocation(Long riderId, String actorEmail, double lat, double lng) {

        checkItIsTheRiderThemselves(riderId, actorEmail);

        Instant savedAt = store.save(riderId, lat, lng);

        // Customers watching an order this rider carries get the new position (M5).
        trackingService.onRiderMoved(riderId, lat, lng);

        // We just wrote it, so answer from what we know. (No extra Redis read.)
        return new LocationResponse(riderId, lat, lng, true, savedAt);
    }

    // GET /api/riders/{id}/location
    public LocationResponse getLocation(Long riderId, String actorEmail) {

        checkItIsTheRiderThemselves(riderId, actorEmail);

        return store.find(riderId)
                .map(LocationResponse::from)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "No location has been reported for this rider yet (or the rider was offline too long)"));
    }

    // GET /api/admin/riders/nearby   (the "nearest riders" query that dispatch will use)
    public List<NearbyRider> findNearbyRiders(Double lat, Double lng, double radiusKm, int limit) {

        if (lat == null || lat < -90 || lat > 90) {
            throw badRequest("lat is required and must be between -90 and 90");
        }
        if (lng == null || lng < -180 || lng > 180) {
            throw badRequest("lng is required and must be between -180 and 180");
        }
        if (radiusKm <= 0 || radiusKm > MAX_RADIUS_KM) {
            throw badRequest("radiusKm must be greater than 0 and at most " + (int) MAX_RADIUS_KM);
        }
        if (limit < 1 || limit > MAX_RESULTS) {
            throw badRequest("limit must be between 1 and " + MAX_RESULTS);
        }

        return store.findNearbyOnline(lat, lng, radiusKm, limit);
    }

    // ------------------------------------------------------------------

    /**
     * The URL rule in SecurityConfig already says "RIDER only". This adds the
     * second half: the id in the URL must be the logged-in rider's OWN id,
     * otherwise one rider could move another rider on the map.
     */
    private void checkItIsTheRiderThemselves(Long riderId, String actorEmail) {

        User actor = userRepository.findByEmail(actorEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        if (!actor.getRoles().contains(Role.RIDER)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only riders have a location");
        }
        if (!actor.getId().equals(riderId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You can only use your own rider id");
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
