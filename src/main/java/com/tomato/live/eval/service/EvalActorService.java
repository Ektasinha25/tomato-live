package com.tomato.live.eval.service;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.auth.security.JwtService;
import com.tomato.live.eval.dto.EvalActorsRequest;
import com.tomato.live.eval.dto.EvalActorsResponse;
import com.tomato.live.eval.dto.EvalActorsResponse.Actor;
import com.tomato.live.restaurant.entity.RestaurantProfile;
import com.tomato.live.restaurant.repository.RestaurantProfileRepository;
import com.tomato.live.rider.entity.RiderProfile;
import com.tomato.live.rider.repository.RiderProfileRepository;
import com.tomato.live.rider.store.RiderLocationStore;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Creates throw-away test users (restaurants, riders, customers, admins)
 * and hands back a ready-to-use JWT for each one.
 *
 * This bean only exists when app.eval.enabled=true (see application.properties).
 * With the flag off, this class - and the controller that uses it - are not
 * created at all, so the endpoint simply does not exist.
 */
@Service
@ConditionalOnProperty(name = "app.eval.enabled", havingValue = "true")
public class EvalActorService {

    private static final int DEFAULT_RIDER_CAPACITY = 1;

    private final UserRepository userRepository;
    private final RiderProfileRepository riderProfileRepository;
    private final RestaurantProfileRepository restaurantProfileRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RiderLocationStore riderLocationStore;

    public EvalActorService(
            UserRepository userRepository,
            RiderProfileRepository riderProfileRepository,
            RestaurantProfileRepository restaurantProfileRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RiderLocationStore riderLocationStore) {

        this.userRepository = userRepository;
        this.riderProfileRepository = riderProfileRepository;
        this.restaurantProfileRepository = restaurantProfileRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.riderLocationStore = riderLocationStore;
    }

    // One transaction: either ALL requested users are created, or none.
    @Transactional
    public EvalActorsResponse createActors(EvalActorsRequest request) {

        int riderCapacity = request.riderCapacity() != null
                ? request.riderCapacity()
                : DEFAULT_RIDER_CAPACITY;

        // A short random text makes every email unique, so the endpoint can be
        // called again and again without clashing with earlier test users.
        String batch = UUID.randomUUID().toString().substring(0, 8);

        // BCrypt is deliberately slow, so hash ONE random password and share it.
        // Nobody ever learns it - the tokens below are how these users log in.
        String sharedPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());

        List<Actor> riders = new ArrayList<>();
        for (int i = 1; i <= count(request.riders()); i++) {
            Actor rider = createUser("rider", i, Role.RIDER, batch, sharedPasswordHash, riderCapacity);
            // Rider profile: same id as the user; holds the capacity.
            riderProfileRepository.save(new RiderProfile(rider.id(), riderCapacity));
            placeRiderNear(request.near(), rider.id());
            riders.add(rider);
        }

        // Restaurants are placed on the map at the "near" point: dispatch looks for
        // riders around the restaurant.
        List<Actor> restaurants = createMany(
                "restaurant", count(request.restaurants()), Role.RESTAURANT, batch, sharedPasswordHash);
        for (Actor restaurant : restaurants) {
            placeRestaurantNear(request.near(), restaurant.id());
        }

        return new EvalActorsResponse(
                riders,
                restaurants,
                createMany("customer", count(request.customers()), Role.CUSTOMER, batch, sharedPasswordHash),
                createMany("admin", count(request.admins()), Role.ADMIN, batch, sharedPasswordHash)
        );
    }

    private List<Actor> createMany(String label, int howMany, Role role, String batch, String passwordHash) {
        List<Actor> actors = new ArrayList<>();
        for (int i = 1; i <= howMany; i++) {
            actors.add(createUser(label, i, role, batch, passwordHash, null));
        }
        return actors;
    }

    private Actor createUser(
            String label, int number, Role role,
            String batch, String passwordHash, Integer capacity) {

        String email = "eval-" + label + "-" + number + "-" + batch + "@eval.tomato.test";
        String name = "Eval " + Character.toUpperCase(label.charAt(0)) + label.substring(1) + " " + number;

        User user = userRepository.save(new User(name, email, passwordHash, Set.of(role)));

        // Same kind of token that /api/auth/login would give this user.
        String token = jwtService.generateToken(user.getId(), user.getEmail(), Set.of(role.name()));

        return new Actor(user.getId(), user.getEmail(), role.name(), token, capacity);
    }

    /**
     * If the request has a "near" point, put the rider on the map close to it
     * (a random spot within about 300 m) so they can be found by the
     * "nearest rider" query straight away. Like any rider they go offline
     * after 60 s unless they start pinging their location.
     */
    private void placeRiderNear(EvalActorsRequest.Near near, Long riderId) {
        if (near == null) {
            return;
        }
        double lat = clamp(near.lat() + ThreadLocalRandom.current().nextDouble(-0.003, 0.003), -90, 90);
        double lng = clamp(near.lng() + ThreadLocalRandom.current().nextDouble(-0.003, 0.003), -180, 180);
        riderLocationStore.save(riderId, lat, lng);
    }

    /** A restaurant stands at the "near" point, give or take about 100 m. */
    private void placeRestaurantNear(EvalActorsRequest.Near near, Long restaurantId) {
        if (near == null) {
            return;
        }
        double lat = clamp(near.lat() + ThreadLocalRandom.current().nextDouble(-0.001, 0.001), -90, 90);
        double lng = clamp(near.lng() + ThreadLocalRandom.current().nextDouble(-0.001, 0.001), -180, 180);
        restaurantProfileRepository.save(new RestaurantProfile(restaurantId, lat, lng));
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private int count(Integer value) {
        return value == null ? 0 : value;
    }
}
