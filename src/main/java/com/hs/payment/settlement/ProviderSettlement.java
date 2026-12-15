package com.hs.payment.settlement;

import jakarta.persistence.*;
import java.time.Instant;

/** One verified external transaction can fund only one Core order. No cross-service FK. */
@Entity
@Table(name = "provider_membership_settlements", uniqueConstraints =
        @UniqueConstraint(name = "uq_provider_settlement_tx", columnNames = {"provider", "transaction_no"}))
class ProviderSettlement {
    @Id @Column(length = 36) String id;
    @Column(nullable = false, length = 8) String provider;
    @Column(name = "transaction_no", nullable = false, length = 64) String transactionNo;
    @Column(name = "order_id", nullable = false, length = 32) String orderId;
    @Column(name = "amount_vnd", nullable = false) int amountVnd;
    @Column(nullable = false, length = 24) String state;
    @Column(name = "updated_at", nullable = false) Instant updatedAt;
}
