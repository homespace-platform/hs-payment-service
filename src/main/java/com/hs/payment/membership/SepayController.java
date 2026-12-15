package com.hs.payment.membership;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/sepay")
@RequiredArgsConstructor
public class SepayController {
    private final SepayProvider provider;

    public record Checkout(@NotBlank String orderId, @Positive int amountVnd, @NotBlank String description) {}

    @PostMapping("/checkout")
    public SepayProvider.Form checkout(@Valid @RequestBody Checkout request) {
        return provider.checkout(request.orderId(), request.amountVnd(), request.description());
    }

    @PostMapping("/authenticate")
    public boolean authenticate(@RequestHeader("X-Secret-Key") String supplied) {
        return provider.sepayAuthenticated(supplied);
    }
}
