package com.tomato.live.eval.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * What POST /api/eval/actors returns: the created actors with their ids and
 * ready-to-use JWT tokens (send as "Authorization: Bearer <token>").
 *
 * The brief only says "actors with IDs, tokens, and capacity", so this exact
 * layout (four lists, each actor has id/email/role/token, riders also have
 * capacity) is our own choice.
 */
public record EvalActorsResponse(
        List<Actor> riders,
        List<Actor> restaurants,
        List<Actor> customers,
        List<Actor> admins
) {

    @JsonInclude(JsonInclude.Include.NON_NULL)   // "capacity" only appears for riders
    public record Actor(
            Long id,
            String email,
            String role,
            String token,
            Integer capacity
    ) {}
}
