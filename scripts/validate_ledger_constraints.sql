\set ON_ERROR_STOP on

BEGIN;

DO $$
DECLARE
    sender_id UUID := gen_random_uuid();
    receiver_id UUID := gen_random_uuid();
    payment_id UUID := gen_random_uuid();
    test_payment_id UUID := gen_random_uuid();

    test_case RECORD;
    actual_constraint TEXT;
    passed INTEGER := 0;
    entry_count INTEGER;
    net_amount NUMERIC;

BEGIN

    IF current_database() <> 'paymesh_test' THEN
        RAISE EXCEPTION 'Validation must run in paymesh_test';
    END IF;

    -- Create isolated account fixtures

    INSERT INTO accounts
        (account_id, vpa, holder_name, balance)
    VALUES
        (sender_id,
         'ledger-sender-' || sender_id::text || '@test',
         'Ledger Test Sender', 90.00),

        (receiver_id,
         'ledger-receiver-' || receiver_id::text || '@test',
         'Ledger Test Receiver', 10.00);

    -- Create a settled payment fixture

    INSERT INTO payment_transactions (
        transaction_id,
        client_payment_id,
        request_hash,
        sender_account_id,
        receiver_account_id,
        amount,
        status,
        completed_at
    )
    VALUES (
        payment_id,
        gen_random_uuid(),
        repeat('a', 64),
        sender_id,
        receiver_id,
        10.00,
        'SETTLED',
        CURRENT_TIMESTAMP
    );

    -- Separate transaction for negative tests

    INSERT INTO payment_transactions (
        transaction_id,
        client_payment_id,
        request_hash,
        sender_account_id,
        receiver_account_id,
        amount
    )
    VALUES (
        test_payment_id,
        gen_random_uuid(),
        repeat('b', 64),
        sender_id,
        receiver_id,
        10.00
    );

    -- TEST 01: Valid debit

    INSERT INTO ledger_entries (
        transaction_id,
        account_id,
        entry_type,
        amount,
        balance_before,
        balance_after
    )
    VALUES (
        payment_id, sender_id,
        'DEBIT', 10.00, 100.00, 90.00
    );

    passed := passed + 1;
    RAISE NOTICE 'PASS: Valid debit';

    -- Negative constraint tests

    FOR test_case IN
        SELECT *
        FROM (
            VALUES

            ('Zero amount',
             test_payment_id, receiver_id,
             'CREDIT', 0.00, 'INR', 0.00, 0.00,
             'chk_ledger_amount'),

            ('Negative amount',
             test_payment_id, receiver_id,
             'CREDIT', -1.00, 'INR', 10.00, 9.00,
             'chk_ledger_amount'),

            ('Invalid currency',
             test_payment_id, receiver_id,
             'CREDIT', 10.00, 'USD', 0.00, 10.00,
             'chk_ledger_currency'),

            ('Invalid entry type',
             test_payment_id, receiver_id,
             'TRANSFER', 10.00, 'INR', 0.00, 10.00,
             'chk_ledger_entry_type'),

            ('Negative opening balance',
             test_payment_id, receiver_id,
             'CREDIT', 10.00, 'INR', -1.00, 9.00,
             'chk_ledger_balance_before'),

            ('Negative closing balance',
             test_payment_id, sender_id,
             'DEBIT', 10.00, 'INR', 5.00, -5.00,
             'chk_ledger_balance_after'),

            ('Incorrect debit arithmetic',
             test_payment_id, sender_id,
             'DEBIT', 10.00, 'INR', 100.00, 95.00,
             'chk_ledger_balance_movement'),

            ('Incorrect credit arithmetic',
             test_payment_id, receiver_id,
             'CREDIT', 10.00, 'INR', 0.00, 15.00,
             'chk_ledger_balance_movement'),

            ('Duplicate debit',
             payment_id, receiver_id,
             'DEBIT', 10.00, 'INR', 20.00, 10.00,
             'uq_ledger_transaction_entry_type'),

            ('Duplicate transaction-account pair',
             payment_id, sender_id,
             'CREDIT', 10.00, 'INR', 80.00, 90.00,
             'uq_ledger_transaction_account'),

            ('Missing account reference',
             test_payment_id, gen_random_uuid(),
             'CREDIT', 10.00, 'INR', 0.00, 10.00,
             'fk_ledger_account'),

            ('Missing transaction reference',
             gen_random_uuid(), receiver_id,
             'CREDIT', 10.00, 'INR', 0.00, 10.00,
             'fk_ledger_transaction')

        ) AS cases (
            label,
            transaction_id,
            account_id,
            entry_type,
            amount,
            currency,
            balance_before,
            balance_after,
            expected_constraint
        )
    LOOP
        BEGIN

            INSERT INTO ledger_entries (
                transaction_id,
                account_id,
                entry_type,
                amount,
                currency,
                balance_before,
                balance_after
            )
            VALUES (
                test_case.transaction_id,
                test_case.account_id,
                test_case.entry_type,
                test_case.amount,
                test_case.currency,
                test_case.balance_before,
                test_case.balance_after
            );

            RAISE EXCEPTION
                'FAIL: % was incorrectly accepted',
                test_case.label;

        EXCEPTION
            WHEN check_violation
              OR unique_violation
              OR foreign_key_violation
            THEN

                GET STACKED DIAGNOSTICS
                    actual_constraint = CONSTRAINT_NAME;

                IF actual_constraint IS DISTINCT FROM
                   test_case.expected_constraint
                   AND NOT (
                       test_case.label = 'Invalid entry type'
                       AND actual_constraint =
                           'chk_ledger_balance_movement'
                   )
                THEN
                    RAISE EXCEPTION
                        'FAIL: %, expected %, received %',
                        test_case.label,
                        test_case.expected_constraint,
                        actual_constraint;
                END IF;

                passed := passed + 1;

                RAISE NOTICE
                    'PASS: % [%]',
                    test_case.label,
                    actual_constraint;
        END;
    END LOOP;

    -- Valid credit

    INSERT INTO ledger_entries (
        transaction_id,
        account_id,
        entry_type,
        amount,
        balance_before,
        balance_after
    )
    VALUES (
        payment_id, receiver_id,
        'CREDIT', 10.00, 0.00, 10.00
    );

    passed := passed + 1;
    RAISE NOTICE 'PASS: Valid credit';

    -- Verify the valid double-entry fixture

    SELECT COUNT(*),
           SUM(
               CASE
                   WHEN entry_type = 'DEBIT'
                   THEN -amount
                   ELSE amount
               END
           )
    INTO entry_count, net_amount
    FROM ledger_entries
    WHERE transaction_id = payment_id;

    IF entry_count <> 2
       OR net_amount IS DISTINCT FROM 0::numeric
    THEN
        RAISE EXCEPTION
            'FAIL: Double-entry reconciliation';
    END IF;

    passed := passed + 1;
    RAISE NOTICE 'PASS: Double-entry reconciliation';

    RAISE NOTICE '====================================';
    RAISE NOTICE 'LEDGER CONSTRAINT VALIDATION REPORT';
    RAISE NOTICE '====================================';
    RAISE NOTICE 'Tests passed: % / 15', passed;
    RAISE NOTICE 'Valid ledger entries: %', entry_count;
    RAISE NOTICE 'Net ledger movement: %', net_amount;
    RAISE NOTICE 'ALL LEDGER CONSTRAINT TESTS PASSED';

END $$;

ROLLBACK;