package com.tomato.live.dispatch.queue;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * The dispatch queue: a plain Redis list of order ids.
 *
 *   order becomes READY  -->  enqueue(id)  -->  [ 42, 57, 61 ]  -->  worker poll()
 *
 * Why a queue? The HTTP request that marks an order READY must answer fast.
 * Finding a rider takes several database and Redis calls, so we only drop
 * the order id here and let the DispatchWorker do the slow part afterwards.
 *
 * Why Redis and not a Java list? A Redis list survives an application
 * restart, and several application instances could share it.
 */
@Component
public class DispatchQueue {

    private static final String KEY = "dispatch:queue";

    private final StringRedisTemplate redis;

    public DispatchQueue(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Add an order to the BACK of the line. */
    public void enqueue(long orderId) {
        redis.opsForList().rightPush(KEY, String.valueOf(orderId));
    }

    /** Take the order at the FRONT of the line, or empty if the line is empty. */
    public Optional<Long> poll() {
        String value = redis.opsForList().leftPop(KEY);
        return value == null ? Optional.empty() : Optional.of(Long.parseLong(value));
    }
}
