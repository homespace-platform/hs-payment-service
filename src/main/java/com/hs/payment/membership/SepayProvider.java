package com.hs.payment.membership;

import com.hs.payment.advice.PaymentErrorCode;
import com.hs.payment.advice.ProviderException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class SepayProvider {
    private final SepaySigner sepaySigner;
    @Value("${homespace.membership.sepay.merchant-id}") private String sepayMerchantId;
    @Value("${homespace.membership.sepay.checkout-url}") private String sepayCheckoutUrl;
    @Value("${homespace.membership.sepay.return-url}") private String sepayReturnUrl;
    @Value("${homespace.membership.sepay.ipn-secret}") private String sepayIpnSecret;

    public SepayProvider(SepaySigner signer) {
        this.sepaySigner = signer;
    }

    public record Form(String paymentUrl, Map<String, String> formFields) {}

    public Form checkout(String orderId, int amountVnd, String description) {
        if (isBlank(sepayMerchantId) || isBlank(sepayCheckoutUrl) || isBlank(sepayReturnUrl)
                || isBlank(sepayIpnSecret) || !sepaySigner.isConfigured()) {
            throw new ProviderException(PaymentErrorCode.MEMBERSHIP_PROVIDER_NOT_CONFIGURED);
        }
        String callback = sepayReturnUrl + (sepayReturnUrl.contains("?") ? "&" : "?") + "orderId=" + orderId;
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("order_amount", String.valueOf(amountVnd));
        fields.put("merchant", sepayMerchantId);
        fields.put("currency", "VND");
        fields.put("operation", "PURCHASE");
        fields.put("order_description", description);
        fields.put("order_invoice_number", orderId);
        fields.put("success_url", callback + "&sepayReturn=success");
        fields.put("error_url", callback + "&sepayReturn=error");
        fields.put("cancel_url", callback + "&sepayReturn=cancel");
        fields.put("signature", sepaySigner.sign(fields));
        return new Form(sepayCheckoutUrl, fields);
    }

    public boolean sepayAuthenticated(String suppliedSecret) {
        return !isBlank(sepayIpnSecret) && suppliedSecret != null
                && MessageDigest.isEqual(sepayIpnSecret.getBytes(StandardCharsets.UTF_8),
                suppliedSecret.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
