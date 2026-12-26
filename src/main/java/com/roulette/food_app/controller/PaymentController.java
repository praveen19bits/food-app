package com.roulette.food_app.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.roulette.food_app.dto.PaymentRequest;
import com.roulette.food_app.service.PaymentResult;
import com.roulette.food_app.service.PaymentService;

import jakarta.validation.Valid;

/** HTTP API for simulated payments (UC-038, UC-039). Responds {@code 404} to users who are not in the group. */
@RestController
@RequestMapping("/api/rounds/{roundId}/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    /**
     * Records a payment. The {@code Idempotency-Key} header is a UUID that the client creates
     * per payment and repeats with every retry.
     *
     * <p>Responds {@code 201} for a new payment, {@code 200} with the existing one for a retry,
     * {@code 400} for invalid data and {@code 409} if the key was used for another payment.
     */
    @PostMapping
    public ResponseEntity<PaymentResult> pay(
            @PathVariable long roundId,
            @RequestHeader("Idempotency-Key") UUID idempotencyKey,
            @Valid @RequestBody PaymentRequest request,
            Authentication authentication) {
        PaymentResult payment = paymentService.pay(
                roundId, authentication.getName(), idempotencyKey, request.amount(), request.currency());
        return ResponseEntity.status(payment.created() ? HttpStatus.CREATED : HttpStatus.OK).body(payment);
    }

    /** Lists the logged-in user's own payments in the round. */
    @GetMapping
    public List<PaymentResult> list(@PathVariable long roundId, Authentication authentication) {
        return paymentService.list(roundId, authentication.getName());
    }
}
