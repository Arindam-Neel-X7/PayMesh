package com.paymesh.account.controller;

import com.paymesh.account.dto.AccountResponse;
import com.paymesh.account.dto.CreateAccountRequest;
import com.paymesh.account.entity.AccountStatus;
import com.paymesh.account.service.AccountService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    // CREATE ACCOUNT

    @PostMapping
    public ResponseEntity<AccountResponse> createAccount(
            @Valid @RequestBody CreateAccountRequest request) {

        AccountResponse response =
                accountService.createAccount(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    // GET ALL ACCOUNTS OR FILTER BY STATUS

    @GetMapping
    public ResponseEntity<List<AccountResponse>> getAccounts(
            @RequestParam(name = "status", required = false)
            AccountStatus status) {

        List<AccountResponse> accounts;

        if (status == null) {
            accounts = accountService.getAllAccounts();
        } else {
            accounts = accountService.getAccountsByStatus(status);
        }

        return ResponseEntity.ok(accounts);
    }

    // GET ACCOUNT BY UUID

    @GetMapping("/{accountId}")
    public ResponseEntity<AccountResponse> getAccountById(
            @PathVariable("accountId") UUID accountId) {

        return ResponseEntity.ok(
                accountService.getAccountById(accountId));
    }

    // GET ACCOUNT BY VPA

    @GetMapping("/vpa/{vpa}")
    public ResponseEntity<AccountResponse> getAccountByVpa(
            @PathVariable("vpa") String vpa) {

        return ResponseEntity.ok(
                accountService.getAccountByVpa(vpa));
    }
}