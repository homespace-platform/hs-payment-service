package com.hs.payment;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class InternalAuthFilter extends OncePerRequestFilter {
    private final byte[] secret;

    public InternalAuthFilter(@Value("${PAYMENT_INTERNAL_SECRET}") String key) {
        if (key.isBlank() || key.length() < 32) {
            throw new IllegalStateException("PAYMENT_INTERNAL_SECRET must contain at least 32 characters");
        }
        secret = key.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!("GET".equals(request.getMethod()) && "/health".equals(request.getRequestURI()))) {
            String supplied = request.getHeader("X-Payment-Secret");
            if (supplied == null || !MessageDigest.isEqual(secret, supplied.getBytes(StandardCharsets.UTF_8))) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                return;
            }
        }
        response.setHeader("Cache-Control", "no-store");
        chain.doFilter(request, response);
    }
}
