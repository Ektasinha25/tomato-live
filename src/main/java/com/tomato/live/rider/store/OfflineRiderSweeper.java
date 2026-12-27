package com.tomato.live.rider.store;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every 10 seconds, forgets riders who have been silent for more than 60 seconds.
 *
 * (@Scheduled methods run on a background timer, not inside any HTTP request.
 *  Scheduling is switched on by @EnableScheduling in TomatoLiveApplication.)
 */
@Component
public class OfflineRiderSweeper {

    private static final Logger log = LoggerFactory.getLogger(OfflineRiderSweeper.class);

    private final RiderLocationStore store;

    public OfflineRiderSweeper(RiderLocationStore store) {
        this.store = store;
    }

    // fixedDelay = wait 10 s AFTER the previous run finished, then run again
    @Scheduled(fixedDelay = 10_000)
    public void sweep() {
        int removed = store.removeOfflineRiders();
        if (removed > 0) {
            log.info("{} rider(s) went offline (no ping for {} s)",
                    removed, RiderLocationStore.OFFLINE_AFTER.toSeconds());
        }
    }
}
