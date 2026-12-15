package com.hs.payment.advice;

public class ProviderException extends RuntimeException {
    private final PaymentErrorCode code;

    public ProviderException(PaymentErrorCode code) {
        super(code.name());
        this.code = code;
    }

    public PaymentErrorCode code() {
        return code;
    }
}
