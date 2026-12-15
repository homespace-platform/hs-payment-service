package com.hs.payment.membership;

import com.hs.payment.advice.ProviderException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

class SepayProviderTest {
    @Test
    void signedFormAndCallbackAuthentication() {
        var provider = configured("test-sepay-secret");
        var checkout = provider.checkout("order1", 49000, "HomeSpace membership STARTER");
        assertEquals("https://example.test/pay", checkout.paymentUrl());
        var fields = checkout.formFields();
        assertEquals("49000", fields.get("order_amount"));
        assertEquals("PURCHASE", fields.get("operation"));
        assertEquals("order1", fields.get("order_invoice_number"));
        assertEquals("https://example.test/return?orderId=order1&sepayReturn=success", fields.get("success_url"));
        assertEquals(new SepaySigner("test-sepay-secret").sign(fields), fields.get("signature"));
        assertFalse(provider.sepayAuthenticated(null));
        assertFalse(provider.sepayAuthenticated("wrong"));
        assertTrue(provider.sepayAuthenticated("test-ipn-secret"));
    }

    @Test
    void incompleteProviderConfigurationIsRejected() {
        for (String field : new String[]{"sepayMerchantId", "sepayCheckoutUrl", "sepayReturnUrl", "sepayIpnSecret"}) {
            var provider = configured("test-sepay-secret");
            ReflectionTestUtils.setField(provider, field, "");
            assertThrows(ProviderException.class, () -> provider.checkout("order1", 49000, "Starter"));
        }
        assertThrows(ProviderException.class, () -> configured("").checkout("order1", 49000, "Starter"));
    }

    private SepayProvider configured(String key) {
        var provider = new SepayProvider(new SepaySigner(key));
        ReflectionTestUtils.setField(provider, "sepayMerchantId", "test");
        ReflectionTestUtils.setField(provider, "sepayCheckoutUrl", "https://example.test/pay");
        ReflectionTestUtils.setField(provider, "sepayReturnUrl", "https://example.test/return");
        ReflectionTestUtils.setField(provider, "sepayIpnSecret", "test-ipn-secret");
        return provider;
    }
}
