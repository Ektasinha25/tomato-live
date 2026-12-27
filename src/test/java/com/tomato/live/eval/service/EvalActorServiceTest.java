package com.tomato.live.eval.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.auth.security.JwtService;
import com.tomato.live.eval.dto.EvalActorsRequest;
import com.tomato.live.eval.dto.EvalActorsResponse;
import com.tomato.live.restaurant.repository.RestaurantProfileRepository;
import com.tomato.live.rider.entity.RiderProfile;
import com.tomato.live.rider.repository.RiderProfileRepository;
import com.tomato.live.rider.store.RiderLocationStore;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Tests EvalActorService without a database (fake repositories). */
@ExtendWith(MockitoExtension.class)
class EvalActorServiceTest {

    @Mock UserRepository userRepository;
    @Mock RiderProfileRepository riderProfileRepository;
    @Mock RestaurantProfileRepository restaurantProfileRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock JwtService jwtService;
    @Mock RiderLocationStore riderLocationStore;
    @InjectMocks EvalActorService service;

    private final AtomicLong nextId = new AtomicLong(100);

    @BeforeEach
    void fakeTheDatabase() {
        lenient().when(passwordEncoder.encode(anyString())).thenReturn("hash");
        lenient().when(jwtService.generateToken(any(), anyString(), any())).thenReturn("token");
        // "Saving" a user gives back a user with a new id, like the database would.
        lenient().when(userRepository.save(any(User.class))).thenAnswer(call -> {
            User given = call.getArgument(0);
            User saved = mock(User.class);
            lenient().when(saved.getId()).thenReturn(nextId.incrementAndGet());
            lenient().when(saved.getEmail()).thenReturn(given.getEmail());
            return saved;
        });
    }

    private EvalActorsRequest request(Integer riders, Integer restaurants, Integer customers,
                                      Integer admins, Integer capacity) {
        return new EvalActorsRequest(riders, restaurants, customers, admins,
                new EvalActorsRequest.Near(18.5204, 73.8567), capacity);
    }

    @Test
    void createsTheRequestedNumberOfEachKindWithTokens() {
        EvalActorsResponse r = service.createActors(request(3, 1, 2, null, 2));

        assertEquals(3, r.riders().size());
        assertEquals(1, r.restaurants().size());
        assertEquals(2, r.customers().size());
        assertEquals(0, r.admins().size());

        assertEquals("RIDER", r.riders().get(0).role());
        assertEquals("RESTAURANT", r.restaurants().get(0).role());
        assertEquals("CUSTOMER", r.customers().get(0).role());
        assertEquals("token", r.restaurants().get(0).token());
    }

    @Test
    void ridersGetTheRequestedCapacityAndAProfileRow() {
        EvalActorsResponse r = service.createActors(request(2, null, null, null, 3));

        assertEquals(3, r.riders().get(0).capacity());

        ArgumentCaptor<RiderProfile> saved = ArgumentCaptor.forClass(RiderProfile.class);
        verify(riderProfileRepository, times(2)).save(saved.capture());
        assertEquals(3, saved.getAllValues().get(0).getCapacity());
        // the profile is keyed by the rider's own user id
        assertEquals(r.riders().get(0).id(), saved.getAllValues().get(0).getUserId());
    }

    @Test
    void capacityDefaultsToOneAndMissingCountsMeanZero() {
        EvalActorsResponse r = service.createActors(request(1, null, null, null, null));

        assertEquals(1, r.riders().get(0).capacity());
        assertTrue(r.restaurants().isEmpty());
        assertTrue(r.customers().isEmpty());
    }

    @Test
    void ridersAreStartedOnTheMapNearThePointGiven() {
        EvalActorsResponse r = service.createActors(request(2, null, null, null, 1));

        ArgumentCaptor<Double> lat = ArgumentCaptor.forClass(Double.class);
        ArgumentCaptor<Double> lng = ArgumentCaptor.forClass(Double.class);
        ArgumentCaptor<Long> id = ArgumentCaptor.forClass(Long.class);
        verify(riderLocationStore, times(2)).save(id.capture(), lat.capture(), lng.capture());

        assertEquals(r.riders().get(0).id(), id.getAllValues().get(0));
        // within about 300 m (0.003 degrees) of the "near" point 18.5204, 73.8567
        for (int i = 0; i < 2; i++) {
            assertEquals(18.5204, lat.getAllValues().get(i), 0.0031);
            assertEquals(73.8567, lng.getAllValues().get(i), 0.0031);
        }
    }

    @Test
    void nobodyIsPlacedOnTheMapWhenThereIsNoNearPoint() {
        service.createActors(new EvalActorsRequest(2, null, null, null, null, 1));

        verify(riderLocationStore, org.mockito.Mockito.never())
                .save(org.mockito.ArgumentMatchers.anyLong(),
                      org.mockito.ArgumentMatchers.anyDouble(),
                      org.mockito.ArgumentMatchers.anyDouble());
    }

    @Test
    void everyActorGetsADifferentEmailAndId() {
        EvalActorsResponse r = service.createActors(request(2, 2, 2, 1, 1));

        List<EvalActorsResponse.Actor> all = new java.util.ArrayList<>();
        all.addAll(r.riders());
        all.addAll(r.restaurants());
        all.addAll(r.customers());
        all.addAll(r.admins());

        Set<String> emails = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        all.forEach(a -> { emails.add(a.email()); ids.add(a.id()); });

        assertEquals(7, all.size());
        assertEquals(7, emails.size());
        assertEquals(7, ids.size());
        assertEquals(Role.ADMIN.name(), r.admins().get(0).role());
    }
}
