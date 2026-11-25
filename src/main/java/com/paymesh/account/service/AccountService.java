package com.paymesh.account.service;

import com.paymesh.account.dto.AccountResponse;
import com.paymesh.account.dto.CreateAccountRequest;
import com.paymesh.account.entity.Account;
import com.paymesh.account.entity.AccountStatus;
import com.paymesh.account.repository.AccountRepository;
import com.paymesh.common.exception.AccountNotFoundException;
import com.paymesh.common.exception.DuplicateVpaException;
import com.paymesh.common.exception.InvalidAccountStateException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@Validated
@Transactional(readOnly = true)
public class AccountService {

    private static final Logger log =
            LoggerFactory.getLogger(AccountService.class);

    private final AccountRepository accountRepository;

    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    // -----------------------------------------
    // CREATE ACCOUNT
    // -----------------------------------------

    @Transactional
    public AccountResponse createAccount(
            @NotNull @Valid CreateAccountRequest request) {

        String vpa = normalizeVpa(request.vpa());

        String holderName = request.holderName().strip();

        if (accountRepository.existsByVpa(vpa)) {
            throw new DuplicateVpaException(vpa);
        }

        Account account = new Account(vpa, holderName);

        try {

            Account savedAccount =
                    accountRepository.saveAndFlush(account);

            log.info(
                    "Account created successfully: accountId={}",
                    savedAccount.getAccountId()
            );

            return toResponse(savedAccount);

        } catch (DataIntegrityViolationException ex) {

            if (isDuplicateVpaViolation(ex)) {
                throw new DuplicateVpaException(vpa);
            }

            throw ex;
        }
    }

    // -----------------------------------------
    // GET ACCOUNT BY UUID
    // -----------------------------------------

    public AccountResponse getAccountById(
            @NotNull UUID accountId) {

        Account account = findAccount(accountId);

        return toResponse(account);
    }

    // -----------------------------------------
    // GET ACCOUNT BY VPA
    // -----------------------------------------

    public AccountResponse getAccountByVpa(
            @NotBlank String vpa) {

        String normalizedVpa = normalizeVpa(vpa);

        Account account = accountRepository
                .findByVpa(normalizedVpa)
                .orElseThrow(() ->
                        new AccountNotFoundException(
                                "Account not found: "
                                        + normalizedVpa));

        return toResponse(account);
    }

    // -----------------------------------------
    // GET ALL ACCOUNTS
    // -----------------------------------------

    public List<AccountResponse> getAllAccounts() {

        return accountRepository
                .findAll(Sort.by("vpa").ascending())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // -----------------------------------------
    // GET ACCOUNTS BY STATUS
    // -----------------------------------------

    public List<AccountResponse> getAccountsByStatus(
            @NotNull AccountStatus status) {

        return accountRepository
                .findAllByStatus(status)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    // -----------------------------------------
    // CONTROLLED ACCOUNT STATUS UPDATE
    // -----------------------------------------

    @Transactional
    public AccountResponse updateAccountStatus(
            @NotNull UUID accountId,
            @NotNull AccountStatus newStatus) {

        Account account = findAccount(accountId);

        AccountStatus previousStatus = account.getStatus();

        try {

            account.changeStatus(newStatus);

        } catch (IllegalStateException ex) {

            throw new InvalidAccountStateException(
                    ex.getMessage());
        }

        Account updatedAccount =
                accountRepository.saveAndFlush(account);

        log.info(
                "Account status processed: accountId={}, oldStatus={}, newStatus={}",
                accountId,
                previousStatus,
                newStatus
        );

        return toResponse(updatedAccount);
    }

    // -----------------------------------------
    // INTERNAL ACCOUNT LOOKUP
    // -----------------------------------------

    private Account findAccount(UUID accountId) {

        return accountRepository
                .findById(accountId)
                .orElseThrow(() ->
                        new AccountNotFoundException(
                                "Account not found: "
                                        + accountId));
    }

    // -----------------------------------------
    // VPA NORMALIZATION
    // -----------------------------------------

    private String normalizeVpa(String vpa) {

        return vpa.strip()
                .toLowerCase(Locale.ROOT);
    }

    // -----------------------------------------
    // DATABASE DUPLICATE DETECTION
    // -----------------------------------------

    private boolean isDuplicateVpaViolation(Throwable error) {

        Throwable cause = error;

        while (cause != null) {

            if (cause instanceof
                    org.hibernate.exception.ConstraintViolationException violation) {

                String constraint = violation.getConstraintName();

                if ("accounts_vpa_key".equalsIgnoreCase(constraint)
                        && "23505".equals(violation.getSQLState())) {

                    return true;
                }
            }

            cause = cause.getCause();
        }

        return false;
    }

    // -----------------------------------------
    // ENTITY TO RESPONSE DTO
    // -----------------------------------------

    private AccountResponse toResponse(Account account) {

        return new AccountResponse(

                account.getAccountId(),
                account.getVpa(),
                account.getHolderName(),
                account.getBalance(),
                account.getCurrency(),
                account.getStatus(),
                account.getVersion(),
                account.getCreatedAt(),
                account.getUpdatedAt()
        );
    }
}