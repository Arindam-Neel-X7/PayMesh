CREATE TABLE payment_transactions (
    transaction_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

    client_payment_id UUID NOT NULL,
    request_hash VARCHAR(64) NOT NULL,

    sender_account_id UUID NOT NULL,
    receiver_account_id UUID NOT NULL,

    amount NUMERIC(19, 2) NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'INR',

    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    rejection_code VARCHAR(100),

    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMPTZ,

    CONSTRAINT fk_payment_sender
        FOREIGN KEY (sender_account_id)
        REFERENCES accounts(account_id),

    CONSTRAINT fk_payment_receiver
        FOREIGN KEY (receiver_account_id)
        REFERENCES accounts(account_id),

    CONSTRAINT uq_payment_client_id
        UNIQUE (sender_account_id, client_payment_id),

    CONSTRAINT chk_payment_amount
        CHECK (amount > 0),

    CONSTRAINT chk_payment_currency
        CHECK (currency = 'INR'),

    CONSTRAINT chk_payment_accounts
        CHECK (sender_account_id <> receiver_account_id),

    CONSTRAINT chk_payment_request_hash
        CHECK (request_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT chk_payment_status
        CHECK (status IN (
            'PENDING',
            'SETTLED',
            'REJECTED'
        )),

    CONSTRAINT chk_payment_completion
        CHECK (
            (status = 'PENDING'
                AND completed_at IS NULL
                AND rejection_code IS NULL)
            OR
            (status = 'SETTLED'
                AND completed_at IS NOT NULL
                AND rejection_code IS NULL)
            OR
            (status = 'REJECTED'
                AND completed_at IS NOT NULL
                AND rejection_code IS NOT NULL
                AND LENGTH(TRIM(rejection_code)) > 0)
        ),

    CONSTRAINT chk_payment_timestamps
        CHECK (
            updated_at >= created_at
            AND (
                completed_at IS NULL
                OR completed_at >= created_at
            )
        )
);

CREATE INDEX idx_payment_sender_created
    ON payment_transactions (
        sender_account_id,
        created_at DESC
    );

CREATE INDEX idx_payment_receiver_created
    ON payment_transactions (
        receiver_account_id,
        created_at DESC
    );

CREATE INDEX idx_payment_status_created
    ON payment_transactions (
        status,
        created_at
    );