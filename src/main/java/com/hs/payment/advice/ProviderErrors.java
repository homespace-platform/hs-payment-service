package com.hs.payment.advice;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ProviderErrors {
    public record Failure(PaymentErrorCode code) {}

    @ExceptionHandler(ProviderException.class)
    public ResponseEntity<Failure> handle(ProviderException error) {
        return ResponseEntity.status(422).body(new Failure(error.code()));
    }
}
