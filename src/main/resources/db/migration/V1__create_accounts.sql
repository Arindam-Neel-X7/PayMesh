CREATE TABLE accounts (
    account_id UUID PRIMARY KEY
        DEFAULT gen_random_uuid(),

    vpa VARCHAR(100) NOT NULL UNIQUE,

    holder_name VARCHAR(150) NOT NULL,

    balance NUMERIC(19, 2) NOT NULL
        DEFAULT 0.00,

    currency CHAR(3) NOT NULL
        DEFAULT 'INR',

    status VARCHAR(20) NOT NULL
        DEFAULT 'ACTIVE',

    version BIGINT NOT NULL
        DEFAULT 0,

    created_at TIMESTAMPTZ NOT NULL
        DEFAULT CURRENT_TIMESTAMP,

    updated_at TIMESTAMPTZ NOT NULL
        DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_accounts_balance
        CHECK (balance >= 0),

    CONSTRAINT chk_accounts_status
        CHECK (
            status IN (
                'ACTIVE',
                'SUSPENDED',
                'CLOSED'
            )
        ),

    CONSTRAINT chk_accounts_currency
        CHECK (currency = 'INR'),

    CONSTRAINT chk_accounts_version
        CHECK (version >= 0)
);