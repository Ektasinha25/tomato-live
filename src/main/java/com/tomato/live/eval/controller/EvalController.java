package com.tomato.live.eval.controller;

import com.tomato.live.eval.dto.EvalActorsRequest;
import com.tomato.live.eval.dto.EvalActorsResponse;
import com.tomato.live.eval.service.EvalActorService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Evaluation / test helper. Only exists when app.eval.enabled=true.
 * With the flag off, POST /api/eval/actors does not exist (404).
 */
@Tag(name = "Evaluation helpers", description = "Only available when the EVAL_ENABLED flag is on")
@SecurityRequirements   // no token needed: the evaluator has no token yet
@ConditionalOnProperty(name = "app.eval.enabled", havingValue = "true")
@RestController
@RequestMapping("/api/eval")
public class EvalController {

    private final EvalActorService evalActorService;

    public EvalController(EvalActorService evalActorService) {
        this.evalActorService = evalActorService;
    }

    @Operation(
            summary = "Create test actors and get their tokens",
            description = "Creates the requested number of riders, restaurants, customers "
                    + "(and optionally admins) and returns each one's id and JWT. "
                    + "Riders get rider_capacity (default 1). Counts default to 0, max 50 each.")
    @PostMapping("/actors")
    public ResponseEntity<EvalActorsResponse> createActors(
            @Valid @RequestBody EvalActorsRequest request) {

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(evalActorService.createActors(request));
    }
}
