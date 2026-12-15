package com.hs.payment.service;

import com.hs.payment.model.EthPaymentQuote;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/internal/v1/eth")
@RequiredArgsConstructor
public class EthController {
    private final WalletService wallet;
    private final EthPaymentChainClient chain;

    public record ChallengeRequest(@NotBlank String orderId, @NotBlank String ownerId, @NotBlank String wallet) {}
    public record VerifyRequest(@NotNull EthPaymentQuote quote, @NotBlank String txHash) {}
    public record Verified(String paymentId, String txHash, Instant minedAt) {}
    public record Unpaid(String paymentId) {}

    @PostMapping("/challenge")
    public WalletService.Challenge challenge(@Valid @RequestBody ChallengeRequest request) {
        return wallet.challenge(request.orderId(), request.ownerId(), request.wallet());
    }

    @PostMapping("/quote")
    public EthPaymentQuote issue(@Valid @RequestBody WalletService.QuoteRequest request) {
        return wallet.issue(request);
    }

    @PostMapping("/verify")
    public Verified verify(@Valid @RequestBody VerifyRequest request) {
        Instant minedAt = chain.verify(request.quote(), request.txHash());
        return new Verified(request.quote().getPaymentId(), request.txHash(), minedAt);
    }

    @PostMapping("/finalized-unpaid")
    public Unpaid finalizedUnpaid(@RequestBody EthPaymentQuote quote) {
        chain.requireFinalizedUnpaid(quote);
        return new Unpaid(quote.getPaymentId());
    }
}
