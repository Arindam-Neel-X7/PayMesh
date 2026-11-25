package com.paymesh.account.repository;

import com.paymesh.account.entity.Account;
import com.paymesh.account.entity.AccountStatus;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AccountRepository
        extends JpaRepository<Account, UUID> {

    Optional<Account> findByVpa(String vpa);

    boolean existsByVpa(String vpa);

    List<Account> findAllByStatus(AccountStatus status);

    long countByStatus(AccountStatus status);
}