package com.mantletechsolutions.paymentshub.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record CreatePaymentRequest(@NotBlank @Size(max = 34) String debtorAccount,
                                   @NotBlank @Size(max = 34) String creditorAccount,
                                   @NotBlank @Size(max = 140) String creditorName,
                                   @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount,
                                   @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
                                   @Size(max = 140) String reference) {
}
