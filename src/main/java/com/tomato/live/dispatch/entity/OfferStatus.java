package com.tomato.live.dispatch.entity;

/** The life of one offer ("rider X, do you want order Y?"). */
public enum OfferStatus {

    PENDING,    // waiting for the rider's answer (at most 30 seconds)
    ACCEPTED,   // the rider said yes: the order now belongs to this rider
    EXPIRED     // 30 seconds passed (or the order went elsewhere): the offer is dead
}
