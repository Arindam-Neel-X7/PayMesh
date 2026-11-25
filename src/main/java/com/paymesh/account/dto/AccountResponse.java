package com.paymesh.account.dto;

import com.paymesh.account.entity.AccountStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountResponse(

        UUID accountId,

        String vpa,

        String holderName,

        BigDecimal balance,

        String currency,

        AccountStatus status,

        Long version,

        Instant createdAt,

        Instant updatedAt

) {
}