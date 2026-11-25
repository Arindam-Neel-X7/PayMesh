CREATE TABLE ledger_entries (

    ledger_entry_id UUID PRIMARY KEY
        DEFAULT gen_random_uuid(),

    transaction_id UUID NOT NULL,

    account_id UUID NOT NULL,

    entry_type VARCHAR(10) NOT NULL,

    amount NUMERIC(19, 2) NOT NULL,

    currency CHAR(3) NOT NULL DEFAULT 'INR',

    balance_before NUMERIC(19, 2) NOT NULL,

    balance_after NUMERIC(19, 2) NOT NULL,

    created_at TIMESTAMPTZ NOT NULL
        DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_ledger_transaction
        FOREIGN KEY (transaction_id)
        REFERENCES payment_transactions(transaction_id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ledger_account
        FOREIGN KEY (account_id)
        REFERENCES accounts(account_id)
        ON DELETE RESTRICT,

    CONSTRAINT uq_ledger_transaction_entry_type
        UNIQUE (transaction_id, entry_type),

    CONSTRAINT uq_ledger_transaction_account
        UNIQUE (transaction_id, account_id),

    CONSTRAINT chk_ledger_entry_type
        CHECK (entry_type IN ('DEBIT', 'CREDIT')),

    CONSTRAINT chk_ledger_amount
        CHECK (amount > 0),

    CONSTRAINT chk_ledger_currency
        CHECK (currency = 'INR'),

    CONSTRAINT chk_ledger_balance_before
        CHECK (balance_before >= 0),

    CONSTRAINT chk_ledger_balance_after
        CHECK (balance_after >= 0),

    CONSTRAINT chk_ledger_balance_movement
        CHECK (
            (
                entry_type = 'DEBIT'
                AND balance_after = balance_before - amount
            )
            OR
            (
                entry_type = 'CREDIT'
                AND balance_after = balance_before + amount
            )
        )
);

CREATE INDEX idx_ledger_account_created
    ON ledger_entries (account_id, created_at DESC);

CREATE INDEX idx_ledger_created
    ON ledger_entries (created_at DESC);