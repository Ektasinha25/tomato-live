package com.tomato.live.rider.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.rider.dto.LocationResponse;
import com.tomato.live.rider.store.NearbyRider;
import com.tomato.live.rider.store.RiderLocation;
import com.tomato.live.rider.store.RiderLocationStore;
import com.tomato.live.tracking.service.TrackingService;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** The location RULES, tested without Redis or a database (fake repository and store). */
@ExtendWith(MockitoExtension.class)
class RiderLocationServiceTest {

    @Mock UserRepository userRepository;
    @Mock RiderLocationStore store;
    @Mock TrackingService trackingService;
    @InjectMocks RiderLocationService service;

    private void loggedInAs(String email, long id, Role role) {
        User user = org.mockito.Mockito.mock(User.class);
        org.mockito.Mockito.lenient().when(user.getId()).thenReturn(id);   // not needed when the role check fails first
        when(user.getRoles()).thenReturn(Set.of(role));
        when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
    }

    private HttpStatus statusOf(ResponseStatusException e) {
        return HttpStatus.valueOf(e.getStatusCode().value());
    }

    // ---------------- POST location ----------------

    @Test
    void aRiderCanSendTheirOwnLocation() {
        loggedInAs("rider@x.test", 7, Role.RIDER);
        Instant now = Instant.parse("2026-12-27T10:00:00Z");
        when(store.save(7, 18.52, 73.85)).thenReturn(now);

        LocationResponse r = service.updateLocation(7L, "rider@x.test", 18.52, 73.85);

        verify(store).save(7, 18.52, 73.85);
        assertEquals(7, r.riderId());
        assertEquals(18.52, r.lat());
        assertEquals(73.85, r.lng());
        assertTrue(r.online());
        assertEquals(now, r.lastSeen());
    }

    @Test
    void aPingIsPassedOnToLiveTracking() {
        loggedInAs("rider@x.test", 7, Role.RIDER);
        when(store.save(7, 18.52, 73.85)).thenReturn(Instant.parse("2026-12-27T10:00:00Z"));

        service.updateLocation(7L, "rider@x.test", 18.52, 73.85);

        verify(trackingService).onRiderMoved(7, 18.52, 73.85);
    }

    @Test
    void aRefusedPingIsNotPassedOnToLiveTracking() {
        loggedInAs("rider@x.test", 7, Role.RIDER);

        assertThrows(ResponseStatusException.class,
                () -> service.updateLocation(8L, "rider@x.test", 18.52, 73.85));

        verify(trackingService, never()).onRiderMoved(anyLong(), anyDouble(), anyDouble());
    }

    @Test
    void aRiderCannotMoveAnotherRider() {
        loggedInAs("rider@x.test", 7, Role.RIDER);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.updateLocation(8L, "rider@x.test", 18.52, 73.85));

        assertEquals(HttpStatus.FORBIDDEN, statusOf(e));
        verify(store, never()).save(anyLong(), anyDouble(), anyDouble());   // nothing was stored
    }

    @Test
    void aNonRiderIsRefusedEvenWithTheirOwnId() {
        loggedInAs("cust@x.test", 5, Role.CUSTOMER);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.updateLocation(5L, "cust@x.test", 18.52, 73.85));

        assertEquals(HttpStatus.FORBIDDEN, statusOf(e));
        verify(store, never()).save(anyLong(), anyDouble(), anyDouble());
    }

    @Test
    void anUnknownUserGets404() {
        when(userRepository.findByEmail("ghost@x.test")).thenReturn(Optional.empty());

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.updateLocation(1L, "ghost@x.test", 18.52, 73.85));

        assertEquals(HttpStatus.NOT_FOUND, statusOf(e));
    }

    // ---------------- GET location ----------------

    @Test
    void aRiderCanReadTheirOwnLastLocation() {
        loggedInAs("rider@x.test", 7, Role.RIDER);
        Instant seen = Instant.parse("2026-12-27T10:00:00Z");
        when(store.find(7)).thenReturn(Optional.of(new RiderLocation(7, 18.52, 73.85, seen, false)));

        LocationResponse r = service.getLocation(7L, "rider@x.test");

        assertEquals(18.52, r.lat());
        assertEquals(false, r.online());      // offline riders are still shown, flagged offline
        assertEquals(seen, r.lastSeen());
    }

    @Test
    void readingALocationThatNeverWasReportedGives404() {
        loggedInAs("rider@x.test", 7, Role.RIDER);
        when(store.find(7)).thenReturn(Optional.empty());

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.getLocation(7L, "rider@x.test"));

        assertEquals(HttpStatus.NOT_FOUND, statusOf(e));
    }

    @Test
    void aRiderCannotReadAnotherRidersLocation() {
        loggedInAs("rider@x.test", 7, Role.RIDER);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.getLocation(8L, "rider@x.test"));

        assertEquals(HttpStatus.FORBIDDEN, statusOf(e));
    }

    // ---------------- nearby ----------------

    @Test
    void nearbyReturnsWhatTheStoreFound() {
        List<NearbyRider> found = List.of(new NearbyRider(1, 0.2), new NearbyRider(2, 0.9));
        when(store.findNearbyOnline(18.52, 73.85, 3, 10)).thenReturn(found);

        assertEquals(found, service.findNearbyRiders(18.52, 73.85, 3, 10));
    }

    @Test
    void nearbyRejectsBadNumbersWith400AndNeverAsksRedis() {
        assertBadRequest(() -> service.findNearbyRiders(91.0, 73.85, 3, 10));     // lat too big
        assertBadRequest(() -> service.findNearbyRiders(18.52, -181.0, 3, 10));   // lng too small
        assertBadRequest(() -> service.findNearbyRiders(null, 73.85, 3, 10));     // lat missing
        assertBadRequest(() -> service.findNearbyRiders(18.52, 73.85, 0, 10));    // radius zero
        assertBadRequest(() -> service.findNearbyRiders(18.52, 73.85, 500, 10));  // radius too large
        assertBadRequest(() -> service.findNearbyRiders(18.52, 73.85, 3, 0));     // limit zero
        assertBadRequest(() -> service.findNearbyRiders(18.52, 73.85, 3, 1000));  // limit too large

        verify(store, never()).findNearbyOnline(anyDouble(), anyDouble(), anyDouble(), anyInt());
    }

    private void assertBadRequest(org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(e));
    }
}
