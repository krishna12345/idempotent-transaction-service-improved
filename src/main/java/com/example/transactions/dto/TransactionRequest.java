package com.example.transactions.dto;

import com.example.transactions.model.TransactionType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record TransactionRequest(
    @NotBlank @Size(max = 100) String transactionId,
    @NotBlank @Size(max = 100) String requestId,
    @NotBlank @Size(max = 100) String accountId,
    @NotNull TransactionType transactionType,
    @NotNull @DecimalMin(value = "0.0", inclusive = false) @Digits(integer = 15, fraction = 4) BigDecimal amount,
    @NotBlank @Pattern(regexp = "[A-Za-z]{3}", message = "must be a 3-letter ISO-style currency code") String currency,
    @Positive long sequenceNumber,
    boolean simulateTransientFailure
) {}
