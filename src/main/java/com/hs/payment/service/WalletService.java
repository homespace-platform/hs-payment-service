package com.hs.payment.service;

import com.hs.payment.advice.ProviderException;
import com.hs.payment.advice.PaymentErrorCode;
import com.hs.payment.model.EthPaymentQuote;
import com.hs.payment.model.EthWalletChallenge;
import com.hs.payment.repository.EthWalletChallengeRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.web3j.utils.Numeric;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WalletService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final EthWalletChallengeRepository challenges;
    private final EthVndPriceService prices;
    private final EthPaymentChainClient chain;
    private final EthPaymentSignatures signatures;
    @Value("${homespace.eth-payment.recipient-address:}") private String recipientAddress;

    public record Challenge(String challengeId, String message, Instant expiresAt) {}
    public record QuoteRequest(@NotBlank String orderId, @NotBlank String ownerId, @Positive int amountVnd,
                               @NotNull Instant expiresAt, Instant upgradeDeadline, @NotBlank String challengeId,
                               @NotBlank String signature, EthPaymentQuote previous) {}

    @Transactional
    public Challenge challenge(String orderId, String ownerId, String wallet) {
        if (!EthPaymentChainClient.address(wallet)) throw new ProviderException(PaymentErrorCode.ETH_PAYMENT_INVALID);
        EthWalletChallenge challenge = new EthWalletChallenge();
        challenge.setId(UUID.randomUUID().toString());
        challenge.setOrderId(orderId);
        challenge.setPayerId(ownerId);
        challenge.setWallet(wallet.toLowerCase(Locale.ROOT));
        challenge.setExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
        challenge.setMessage("HomeSpace Sepolia membership wallet ownership\nOrder: " + orderId
                + "\nOwner: " + ownerId + "\nWallet: " + challenge.getWallet()
                + "\nNonce: " + challenge.getId() + "\nExpires at: " + challenge.getExpiresAt());
        challenges.save(challenge);
        return new Challenge(challenge.getId(), challenge.getMessage(), challenge.getExpiresAt());
    }

    // Core serializes issuance under the order lock and persists the returned signature before exposing it.
    @Transactional
    public EthPaymentQuote issue(QuoteRequest request) {
        String orderId = request.orderId();
        String ownerId = request.ownerId();
        if (!Instant.now().isBefore(request.expiresAt()))
            throw new ProviderException(PaymentErrorCode.ETH_PAYMENT_INVALID);
        EthWalletChallenge challenge = challenges.findByIdForUpdate(request.challengeId())
                .orElseThrow(() -> new ProviderException(PaymentErrorCode.ETH_PAYMENT_INVALID));
        if (!orderId.equals(challenge.getOrderId()) || !ownerId.equals(challenge.getPayerId())
                || challenge.getConsumedAt() != null || !Instant.now().isBefore(challenge.getExpiresAt())
                || !EthPaymentSignatures.ownsWallet(challenge.getMessage(), request.signature(), challenge.getWallet()))
            throw new ProviderException(PaymentErrorCode.ETH_PAYMENT_INVALID);
        EthPaymentQuote previous = request.previous();
        if (previous != null) {
            if (previous.getConfirmedAt() != null)
                throw new ProviderException(PaymentErrorCode.ETH_PAYMENT_INVALID);
            if (Instant.now().isBefore(previous.getExpiresAt())) {
                if (!previous.getPayerWallet().equalsIgnoreCase(challenge.getWallet()))
                    throw new ProviderException(PaymentErrorCode.ETH_QUOTE_ALREADY_ISSUED);
                challenge.setConsumedAt(Instant.now());
                challenges.save(challenge);
                return previous;
            }
            chain.requireFinalizedUnpaid(previous);
        }
        if (!EthPaymentChainClient.address(recipientAddress))
            throw new ProviderException(PaymentErrorCode.ETH_PAYMENT_NOT_CONFIGURED);
        String contract = chain.contractAddress();
        if (recipientAddress.equalsIgnoreCase(contract))
            throw new ProviderException(PaymentErrorCode.ETH_PAYMENT_NOT_CONFIGURED);
        chain.requireQuoteSigner(signatures.signerAddress());
        Instant now = Instant.now();
        var price = prices.currentPrice(now);
        BigInteger wei = EthVndPriceService.weiFor(BigDecimal.valueOf(request.amountVnd()), price.ethVnd());
        EthPaymentQuote quote = new EthPaymentQuote();
        byte[] id = new byte[32];
        RANDOM.nextBytes(id);
        quote.setPaymentId(Numeric.toHexString(id));
        quote.setOrderId(orderId);
        quote.setPayerWallet(challenge.getWallet());
        quote.setRecipientWallet(recipientAddress.toLowerCase(Locale.ROOT));
        quote.setContractAddress(contract);
        quote.setAmountVnd(BigDecimal.valueOf(request.amountVnd()));
        quote.setEthVnd(price.ethVnd());
        quote.setAmountWei(wei.toString());
        quote.setPriceUpdatedAt(price.updatedAt());
        Instant expiresAt = now.plus(Duration.ofMinutes(10));
        if (request.expiresAt().isBefore(expiresAt)) expiresAt = request.expiresAt();
        if (request.upgradeDeadline() != null
                && request.upgradeDeadline().minusNanos(1).isBefore(expiresAt))
            expiresAt = request.upgradeDeadline().minusNanos(1);
        if (!now.isBefore(expiresAt)) throw new ProviderException(PaymentErrorCode.ETH_PAYMENT_INVALID);
        quote.setExpiresAt(expiresAt);
        quote.setSignature(signatures.sign(quote, contract));
        challenge.setConsumedAt(now);
        challenges.save(challenge);
        return quote;
    }

}
