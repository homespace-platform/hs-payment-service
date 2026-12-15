package com.hs.payment.model;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/** Signed quote exchanged with Core. This is a wire value, never a JPA entity. */
@Getter
@Setter
public class EthPaymentQuote {
    private String paymentId;

    private String orderId;

    private String payerWallet;

    private String recipientWallet;

    private String contractAddress;

    private BigDecimal amountVnd;

    private BigDecimal ethVnd;

    private String amountWei;

    private Instant priceUpdatedAt;

    private Instant expiresAt;

    private String signature;

    private String transactionHash;

    private Instant confirmedAt;
}
