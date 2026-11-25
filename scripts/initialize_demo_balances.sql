\set ON_ERROR_STOP on

BEGIN;

SET LOCAL lock_timeout = '5s';

DO $$
DECLARE
    updated_rows INTEGER;
    total_balance NUMERIC;

BEGIN

    -- Prevent execution against another database.

    IF current_database() <> 'paymesh' THEN

        RAISE EXCEPTION
            'Demo funding must run against the paymesh database';

    END IF;

    -- Prevent concurrent access during initialization.
    -- The PayMesh application must be stopped.

    LOCK TABLE
        accounts,
        payment_transactions,
        ledger_entries
    IN ACCESS EXCLUSIVE MODE;

    -- Prevent funding after payment activity has started.

    IF EXISTS (
        SELECT 1 FROM payment_transactions
    ) THEN

        RAISE EXCEPTION
            'Funding refused: payment transactions already exist';

    END IF;

    IF EXISTS (
        SELECT 1 FROM ledger_entries
    ) THEN

        RAISE EXCEPTION
            'Funding refused: ledger entries already exist';

    END IF;

    -- Require the original two-account environment.

    IF (SELECT COUNT(*) FROM accounts) <> 2 THEN

        RAISE EXCEPTION
            'Funding refused: expected exactly two demo accounts';

    END IF;

    -- Require pristine account balances and versions.

    IF (
        SELECT COUNT(*)
        FROM accounts
        WHERE vpa IN (
            'alice@paymesh',
            'bob@paymesh'
        )
        AND balance = 0.00
        AND version = 0
        AND status = 'ACTIVE'
        AND currency = 'INR'
    ) <> 2 THEN

        RAISE EXCEPTION
            'Funding refused: accounts are not in their initial state';

    END IF;

    -- Initialize simulated opening balances.

    UPDATE accounts
    SET balance = CASE

        WHEN vpa = 'alice@paymesh'
            THEN 5000.00

        WHEN vpa = 'bob@paymesh'
            THEN 1000.00

        END,

        version = version + 1,

        updated_at = GREATEST(
            updated_at,
            clock_timestamp()
        )

    WHERE vpa IN (
        'alice@paymesh',
        'bob@paymesh'
    );

    GET DIAGNOSTICS
        updated_rows = ROW_COUNT;

    IF updated_rows <> 2 THEN

        RAISE EXCEPTION
            'Funding failed: expected two updated accounts';

    END IF;

    SELECT SUM(balance)
    INTO total_balance
    FROM accounts;

    IF total_balance IS DISTINCT FROM 6000.00 THEN

        RAISE EXCEPTION
            'Funding failed: unexpected total balance';

    END IF;

    RAISE NOTICE '====================================';
    RAISE NOTICE 'PAYMESH DEMO FUNDING REPORT';
    RAISE NOTICE '====================================';

    RAISE NOTICE 'Accounts funded: %', updated_rows;
    RAISE NOTICE 'Alice opening balance: INR 5000.00';
    RAISE NOTICE 'Bob opening balance: INR 1000.00';
    RAISE NOTICE 'Total demo funds: INR %', total_balance;
    RAISE NOTICE 'DEMO FUNDING VALIDATION PASSED';

END $$;

COMMIT;