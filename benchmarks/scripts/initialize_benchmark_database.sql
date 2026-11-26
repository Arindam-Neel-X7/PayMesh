\set ON_ERROR_STOP on

BEGIN;

SET LOCAL lock_timeout = '5s';

DO $$
DECLARE
    account_count BIGINT;
    total_funds NUMERIC;

BEGIN

    -- Restrict execution to the benchmark database.
    IF current_database() <> 'paymesh_benchmark' THEN
        RAISE EXCEPTION
            'Initialization refused: incorrect database';
    END IF;

    LOCK TABLE
        accounts,
        payment_transactions,
        ledger_entries
    IN ACCESS EXCLUSIVE MODE;

    -- Verify required Flyway migrations.
    IF (
        SELECT COUNT(*)
        FROM flyway_schema_history
        WHERE version IN ('1', '2', '3')
          AND success = TRUE
    ) <> 3 THEN
        RAISE EXCEPTION
            'Initialization refused: missing migrations';
    END IF;

    -- Never overwrite existing financial records.
    IF EXISTS (SELECT 1 FROM accounts) THEN
        RAISE EXCEPTION
            'Initialization refused: accounts already exist';
    END IF;

    IF EXISTS (SELECT 1 FROM payment_transactions) THEN
        RAISE EXCEPTION
            'Initialization refused: payments already exist';
    END IF;

    IF EXISTS (SELECT 1 FROM ledger_entries) THEN
        RAISE EXCEPTION
            'Initialization refused: ledger entries already exist';
    END IF;

    -- Deterministic synthetic benchmark accounts.
    INSERT INTO accounts (
        account_id,
        vpa,
        holder_name,
        balance,
        currency,
        status,
        version
    )
    VALUES
        (
            'a2ae8da1-b1d0-4c1f-a069-6b6e5936d93b',
            'alice@paymesh',
            'Alice',
            5000.00,
            'INR',
            'ACTIVE',
            0
        ),
        (
            'b8b2fd7d-efc0-4675-b85e-e103fc6adba3',
            'bob@paymesh',
            'Bob',
            1000.00,
            'INR',
            'ACTIVE',
            0
        ),
        (
            'eca79ad0-03bd-479a-a1e0-c0451f663844',
            'carol@paymesh',
            'Carol',
            2500.00,
            'INR',
            'ACTIVE',
            0
        ),
        (
            '52d36bad-c1d5-49be-8aa7-50052f8329db',
            'dave@paymesh',
            'Dave',
            500.00,
            'INR',
            'ACTIVE',
            0
        );

    SELECT COUNT(*), SUM(balance)
    INTO account_count, total_funds
    FROM accounts;

    IF account_count <> 4 THEN
        RAISE EXCEPTION
            'Initialization failed: expected four accounts';
    END IF;

    IF total_funds IS DISTINCT FROM 9000.00 THEN
        RAISE EXCEPTION
            'Initialization failed: incorrect total funds';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM accounts
        WHERE version <> 0
           OR status <> 'ACTIVE'
           OR currency <> 'INR'
    ) THEN
        RAISE EXCEPTION
            'Initialization failed: invalid account state';
    END IF;

    RAISE NOTICE '========================================';
    RAISE NOTICE 'PAYMESH BENCHMARK INITIALIZATION V1.1';
    RAISE NOTICE '========================================';

    RAISE NOTICE 'Database: %', current_database();
    RAISE NOTICE 'Accounts created: %', account_count;
    RAISE NOTICE 'Deterministic account UUIDs: ENABLED';

    RAISE NOTICE 'Alice: INR 5000.00';
    RAISE NOTICE 'Bob: INR 1000.00';
    RAISE NOTICE 'Carol: INR 2500.00';
    RAISE NOTICE 'Dave: INR 500.00';

    RAISE NOTICE 'Total funds: INR %', total_funds;
    RAISE NOTICE 'BENCHMARK INITIALIZATION PASSED';

END $$;

COMMIT;