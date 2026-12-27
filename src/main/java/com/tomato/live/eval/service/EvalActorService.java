package com.tomato.live.eval.service;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.auth.security.JwtService;
import com.tomato.live.eval.dto.EvalActorsRequest;
import com.tomato.live.eval.dto.EvalActorsResponse;
import com.tomato.live.eval.dto.EvalActorsResponse.Actor;
import com.tomato.live.rider.entity.RiderProfile;
import com.tomato.live.rider.repository.RiderProfileRepository;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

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
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public EvalActorService(
            UserRepository userRepository,
            RiderProfileRepository riderProfileRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {

        this.userRepository = userRepository;
        this.riderProfileRepository = riderProfileRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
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
            riders.add(rider);
        }

        return new EvalActorsResponse(
                riders,
                createMany("restaurant", count(request.restaurants()), Role.RESTAURANT, batch, sharedPasswordHash),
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

    private int count(Integer value) {
        return value == null ? 0 : value;
    }
}
