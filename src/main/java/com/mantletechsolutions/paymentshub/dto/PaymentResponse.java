package com.mantletechsolutions.paymentshub.dto;

import com.mantletechsolutions.paymentshub.model.Payment;
import com.mantletechsolutions.paymentshub.model.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(UUID id,
        PaymentStatus status,
        String debtorAccount,
        String creditorAccount,
        String creditorName,
        BigDecimal amount,
        String currency,
        String reference,
        Instant createdAt) {

    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(
                payment.getId(), payment.getStatus(),
                payment.getDebtorAccount(), payment.getCreditorAccount(),
                payment.getCreditorName(), payment.getAmount(),
                payment.getCurrency(), payment.getReference(),
                payment.getCreatedAt());
    }
}
