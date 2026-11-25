package com.paymesh.account.service;

import com.paymesh.account.entity.Account;

import java.util.Objects;

public record LockedAccounts(

        Account sender,

        Account receiver

) {

    public LockedAccounts {

        Objects.requireNonNull(
                sender,
                "Sender account is required"
        );

        Objects.requireNonNull(
                receiver,
                "Receiver account is required"
        );
    }
}