package com.tomato.live.tracking.service;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The "switchboard": remembers which open connections are watching which
 * order, and pushes messages down them. It knows nothing about orders or
 * riders (that is TrackingService's job) - only about connections.
 *
 * What is SSE? "Server-Sent Events": the browser/app makes ONE normal GET
 * request and the server simply never finishes the answer. Whenever there is
 * news it writes another small text block into that same answer:
 *
 *      event: location
 *      data: {"order_id":42,"lat":18.53,...}
 *
 * An SseEmitter is Spring's handle on one such open answer.
 *
 * Sending happens on background threads, so a customer on a slow connection
 * can never hold up a rider's location ping or a restaurant's status change.
 *
 * The registry lives in this application's memory. That is fine for one
 * deployable; with several instances we would pass the news through Redis
 * pub/sub instead (see the limits in the M5 PDF).
 */
@Component
public class TrackingHub {

    private static final Logger log = LoggerFactory.getLogger(TrackingHub.class);

    // order id -> the connections watching that order
    private final Map<Long, Set<SseEmitter>> watchers = new ConcurrentHashMap<>();

    private final ExecutorService senders = Executors.newFixedThreadPool(8, runnable -> {
        Thread t = new Thread(runnable, "tracking-sender-" + THREAD_NUMBER.incrementAndGet());
        t.setDaemon(true);
        return t;
    });
    private static final AtomicInteger THREAD_NUMBER = new AtomicInteger();

    private final long timeoutMillis;

    public TrackingHub(@Value("${app.tracking.timeout-minutes:30}") long timeoutMinutes) {
        this.timeoutMillis = timeoutMinutes * 60_000;
    }

    // ---------------- connections ----------------

    /** Opens a new connection for this order and remembers it. */
    public SseEmitter register(Long orderId) {

        SseEmitter emitter = new SseEmitter(timeoutMillis);

        watchers.compute(orderId, (id, set) -> {
            Set<SseEmitter> updated = set != null ? set : ConcurrentHashMap.newKeySet();
            updated.add(emitter);
            return updated;
        });

        // However the connection ends (finished, timed out, client left, error),
        // forget it. Otherwise the list would grow forever.
        emitter.onCompletion(() -> forget(orderId, emitter));
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> forget(orderId, emitter));

        return emitter;
    }

    /** Is anybody at all watching? (Lets a rider's ping skip all the work when the answer is no.) */
    public boolean hasAnyWatchers() {
        return !watchers.isEmpty();
    }

    public boolean hasWatchers(Long orderId) {
        return watchers.containsKey(orderId);
    }

    private void forget(Long orderId, SseEmitter emitter) {
        watchers.compute(orderId, (id, set) -> {
            if (set == null) {
                return null;
            }
            set.remove(emitter);
            return set.isEmpty() ? null : set;       // returning null removes the entry
        });
    }

    // ---------------- sending ----------------

    /** Sends right now on the calling thread (used for the first message of a new connection). */
    public boolean sendNow(SseEmitter emitter, String eventName, Object data) {

        // An emitter must not be written by two threads at the same time.
        synchronized (emitter) {
            try {
                emitter.send(SseEmitter.event()
                        .name(eventName)
                        .data(data, MediaType.APPLICATION_JSON));
                return true;
            } catch (IOException | IllegalStateException e) {
                return false;                        // the client has gone away
            }
        }
    }

    /** Sends to everybody watching this order, in the background. */
    public void publish(Long orderId, String eventName, Object data) {
        publish(orderId, eventName, data, false);
    }

    /** Same, and then closes every connection of this order (it is finished). */
    public void publishLast(Long orderId, String eventName, Object data) {
        publish(orderId, eventName, data, true);
    }

    private void publish(Long orderId, String eventName, Object data, boolean closeAfterwards) {

        Set<SseEmitter> targets = watchers.get(orderId);
        if (targets == null) {
            return;
        }
        List<SseEmitter> snapshot = new ArrayList<>(targets);

        senders.execute(() -> {
            for (SseEmitter emitter : snapshot) {
                boolean delivered = sendNow(emitter, eventName, data);

                if (!delivered) {
                    forget(orderId, emitter);
                } else if (closeAfterwards) {
                    complete(orderId, emitter);
                }
            }
        });
    }

    /** Ends one connection normally. */
    public void complete(Long orderId, SseEmitter emitter) {
        forget(orderId, emitter);
        try {
            emitter.complete();
        } catch (RuntimeException e) {
            log.debug("Connection was already closed: {}", e.toString());
        }
    }

    // ---------------- keep-alive ----------------

    /**
     * Every 15 s send an invisible comment line to every open connection.
     * Without it, proxies and load balancers close connections that stay quiet
     * (a rider can be stationary for minutes). It also finds dead connections.
     */
    @Scheduled(fixedDelay = 15_000)
    public void sendKeepAlive() {

        watchers.forEach((orderId, set) -> {
            List<SseEmitter> snapshot = new ArrayList<>(set);
            senders.execute(() -> {
                for (SseEmitter emitter : snapshot) {
                    boolean alive;
                    synchronized (emitter) {
                        try {
                            emitter.send(SseEmitter.event().comment("keepalive"));
                            alive = true;
                        } catch (IOException | IllegalStateException e) {
                            alive = false;
                        }
                    }
                    if (!alive) {
                        forget(orderId, emitter);
                    }
                }
            });
        });
    }

    @PreDestroy
    void shutdown() {
        senders.shutdownNow();
    }
}
