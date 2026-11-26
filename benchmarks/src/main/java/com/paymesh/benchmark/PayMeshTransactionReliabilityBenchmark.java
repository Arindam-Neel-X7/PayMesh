package com.paymesh.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;

import java.io.BufferedWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

public class PayMeshTransactionReliabilityBenchmark {

    private static final String BASE_URL =
            "http://127.0.0.1:8081";

    private static final String SENDER = "alice@paymesh";
    private static final String RECEIVER = "bob@paymesh";

    private static final BigDecimal ONE =
            new BigDecimal("1.00");

    private static final BigDecimal CENT =
            new BigDecimal("0.01");

    private static final ObjectMapper JSON =
            new ObjectMapper().enable(
                    DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS
            );

    private static final Map<String, UUID> EXPECTED_IDS = Map.of(
            "alice@paymesh",
            UUID.fromString("a2ae8da1-b1d0-4c1f-a069-6b6e5936d93b"),
            "bob@paymesh",
            UUID.fromString("b8b2fd7d-efc0-4675-b85e-e103fc6adba3"),
            "carol@paymesh",
            UUID.fromString("eca79ad0-03bd-479a-a1e0-c0451f663844"),
            "dave@paymesh",
            UUID.fromString("52d36bad-c1d5-49be-8aa7-50052f8329db")
    );

    private record Account(
            UUID id,
            BigDecimal balance,
            long version
    ) {}

    private record Payment(
            UUID clientId,
            UUID senderId,
            UUID receiverId,
            BigDecimal amount,
            String payload
    ) {}

    private record Sample(
            Payment payment,
            int httpStatus,
            JsonNode body,
            double latencyMs,
            String error
    ) {}

    private record Result(
            int submissions,
            int settled,
            int rejected
    ) {}

    private static final Set<UUID> TRANSACTION_IDS =
            new HashSet<>();

    private static final Set<UUID> LEDGER_IDS =
            new HashSet<>();

    public static void main(String[] args) throws Exception {

        String mode = System.getProperty("paymesh.mode", "smoke");

        require(
                Set.of("smoke", "full").contains(mode),
                "Invalid benchmark mode"
        );

        boolean smoke = mode.equals("smoke");

        Path directory = Path.of(
                System.getProperty(
                        "paymesh.output",
                        "results/paymesh/reliability/" + mode
                )
        );

        Files.createDirectories(directory);

        String timestamp = LocalDateTime.now().format(
                DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")
        );

        Path rawFile = directory.resolve(
                "reliability_raw_" + timestamp + ".csv"
        );

        Path summaryFile = directory.resolve(
                "reliability_summary_" + timestamp + ".csv"
        );

        int batches = 0;
        int submissions = 0;
        int settlements = 0;
        int rejections = 0;

        System.out.println("========================================");
        System.out.println(" PAYMESH TRANSACTION RELIABILITY TEST");
        System.out.println("========================================");
        System.out.println("Target: " + BASE_URL);
        System.out.println("Mode: " + mode);
        System.out.println("Java: " + System.getProperty("java.version"));

        try (
                HttpClient client = HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .version(HttpClient.Version.HTTP_1_1)
                        .build();

                BufferedWriter raw = Files.newBufferedWriter(
                        rawFile,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE
                );

                BufferedWriter summary = Files.newBufferedWriter(
                        summaryFile,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE
                )
        ) {

            Map<String, Account> initial = getAccounts(client);

            verifyOpeningState(initial, smoke);

            BigDecimal initialFunds = total(initial);

            raw.write(
                    "scenario,clients,repetition,client_payment_id,"
                    + "transaction_id,amount,http_status,outcome,"
                    + "rejection_code,persisted_status,ledger_entries,"
                    + "response_consistent,latency_ms,error\n"
            );

            summary.write(
                    "scenario,clients,repetition,amount,"
                    + "submissions,expected_settlements,"
                    + "actual_settlements,expected_rejections,"
                    + "actual_rejections,missing_or_unverified,"
                    + "inconsistent_responses,http_errors,"
                    + "false_confirmations,mean_ms,p95_ms,"
                    + "duration_seconds,balance_discrepancy,"
                    + "non_negative_balances,ledger_pass,"
                    + "balance_pass,business_pass,result\n"
            );

            raw.flush();
            summary.flush();

            int[] levels = smoke
                    ? new int[]{3}
                    : new int[]{3, 5, 10};

            int repetitions = smoke ? 1 : 5;

            for (int clients : levels) {

                for (int run = 1; run <= repetitions; run++) {

                    Result result = executeBatch(
                            client,
                            "DISTINCT_VALID",
                            clients,
                            run,
                            ONE,
                            clients,
                            raw,
                            summary
                    );

                    batches++;
                    submissions += result.submissions();
                    settlements += result.settled();
                    rejections += result.rejected();

                    Thread.sleep(250);
                }
            }

            if (!smoke) {

                for (int clients : levels) {

                    BigDecimal balance = getAccounts(client)
                            .get(SENDER).balance();

                    BigDecimal amount = balance.divide(
                            BigDecimal.valueOf(2),
                            2,
                            RoundingMode.DOWN
                    ).add(CENT);

                    require(
                            amount.compareTo(balance) <= 0,
                            "Payment exceeds opening balance"
                    );

                    require(
                            amount.multiply(BigDecimal.valueOf(2))
                                    .compareTo(balance) > 0,
                            "Invalid competing-funds workload"
                    );

                    Result result = executeBatch(
                            client,
                            "COMPETING_FUNDS",
                            clients,
                            1,
                            amount,
                            1,
                            raw,
                            summary
                    );

                    batches++;
                    submissions += result.submissions();
                    settlements += result.settled();
                    rejections += result.rejected();

                    Thread.sleep(250);
                }
            }

            Map<String, Account> finalAccounts =
                    getAccounts(client);

            require(
                    total(finalAccounts).compareTo(initialFunds) == 0,
                    "Final fund conservation failure"
            );

            require(
                    batches == (smoke ? 1 : 18),
                    "Unexpected batch count"
            );

            require(
                    submissions == (smoke ? 3 : 108),
                    "Unexpected submission count"
            );

            require(
                    settlements == (smoke ? 3 : 93),
                    "Unexpected settlement count"
            );

            require(
                    rejections == (smoke ? 0 : 15),
                    "Unexpected rejection count"
            );

            require(
                    TRANSACTION_IDS.size() == submissions,
                    "Unexpected unique transaction count"
            );

            require(
                    LEDGER_IDS.size() == settlements * 2,
                    "Unexpected ledger entry count"
            );

            System.out.println("\n========================================");
            System.out.println(" FINAL RELIABILITY REPORT");
            System.out.println("========================================");

            System.out.println("Completed batches: " + batches);
            System.out.println("Passed batches: " + batches);
            System.out.println("Failed batches: 0");

            System.out.println("Total submissions: " + submissions);
            System.out.println("Verified settlements: " + settlements);
            System.out.println("Verified rejections: " + rejections);

            System.out.println(
                    "Verified ledger entries: " + LEDGER_IDS.size()
            );

            System.out.println("False confirmations: 0");
            System.out.println("Missing or unverified payments: 0");
            System.out.println("Inconsistent responses: 0");

            System.out.println("Initial funds: " + initialFunds);
            System.out.println("Final funds: " + total(finalAccounts));

            System.out.println(
                    "Balance discrepancy: "
                    + total(finalAccounts).subtract(initialFunds)
            );

            finalAccounts.forEach(
                    (vpa, account) -> System.out.println(
                            vpa + ": " + account.balance()
                            + " | version=" + account.version()
                    )
            );

            System.out.println("Financial integrity: PASS");
            System.out.println("Business correctness: PASS");

            System.out.println("Raw CSV: " + rawFile.toAbsolutePath());
            System.out.println("Summary CSV: " + summaryFile.toAbsolutePath());

            System.out.println(
                    "\nRELIABILITY BENCHMARK COMPLETED SUCCESSFULLY"
            );
        }
    }

    private static Result executeBatch(
            HttpClient client,
            String scenario,
            int clients,
            int repetition,
            BigDecimal amount,
            int expectedSettlements,
            BufferedWriter raw,
            BufferedWriter summary
    ) throws Exception {

        Map<String, Account> before = getAccounts(client);

        Account sender = before.get(SENDER);
        Account receiver = before.get(RECEIVER);

        require(
                sender.balance().compareTo(
                        amount.multiply(
                                BigDecimal.valueOf(expectedSettlements)
                        )
                ) >= 0,
                "Insufficient benchmark funds"
        );

        List<Payment> payments = new ArrayList<>();

        for (int i = 0; i < clients; i++) {

            UUID clientId = UUID.randomUUID();

            String payload = JSON.writeValueAsString(
                    Map.of(
                            "clientPaymentId", clientId,
                            "senderAccountId", sender.id(),
                            "receiverAccountId", receiver.id(),
                            "amount", amount,
                            "currency", "INR"
                    )
            );

            payments.add(new Payment(
                    clientId,
                    sender.id(),
                    receiver.id(),
                    amount,
                    payload
            ));
        }

        System.out.printf(
                "%n[%s | %d clients | Run %d]%n",
                scenario, clients, repetition
        );

        System.out.println("Amount per payment: " + amount);

        payments.forEach(
                payment -> System.out.println(
                        "Client payment ID: " + payment.clientId()
                )
        );

        CountDownLatch ready = new CountDownLatch(clients);
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<Sample>> futures = new ArrayList<>();
        List<Sample> samples = new ArrayList<>();

        double duration;

        try (ExecutorService executor =
                     Executors.newVirtualThreadPerTaskExecutor()) {

            try {

                for (Payment payment : payments) {

                    futures.add(executor.submit(() -> {

                        ready.countDown();
                        startGate.await();

                        return submit(client, payment);
                    }));
                }

                require(
                        ready.await(30, TimeUnit.SECONDS),
                        "Worker initialization timeout"
                );

                long start = System.nanoTime();

                startGate.countDown();

                for (Future<Sample> future : futures) {

                    samples.add(
                            future.get(60, TimeUnit.SECONDS)
                    );
                }

                duration = (System.nanoTime() - start)
                        / 1_000_000_000.0;

            } finally {

                startGate.countDown();
                executor.shutdownNow();
            }
        }

        int settled = 0;
        int rejected = 0;
        int missing = 0;
        int inconsistent = 0;
        int httpErrors = 0;
        int falseConfirmations = 0;

        boolean ledgerPass = true;

        Map<BigDecimal, BigDecimal> debitChain = new HashMap<>();
        Map<BigDecimal, BigDecimal> creditChain = new HashMap<>();
        Map<BigDecimal, BigDecimal> pairedOpeningBalances =
                new HashMap<>();

        for (Sample sample : samples) {

            JsonNode body = sample.body();

            String outcome = body.path("status").asText("UNKNOWN");

            String transactionId =
                    body.path("transactionId").asText("");

            String rejectionCode =
                    body.path("rejectionCode").asText("");

            String persistedStatus = "UNVERIFIED";

            int ledgerCount = -1;

            boolean consistent = false;

            String error = sample.error();

            if (sample.httpStatus() != 200) {
                httpErrors++;
            }

            try {

                UUID tx = UUID.fromString(transactionId);

                JsonNode persisted = get(
                        client,
                        "/api/payments/" + tx
                );

                persistedStatus = persisted.path("status").asText();

                require(
                        sample.httpStatus() == 200,
                        "Unexpected HTTP status"
                );

                verifyPayment(
                        body, sample.payment(), tx
                );

                verifyPayment(
                        persisted, sample.payment(), tx
                );

                require(
                        outcome.equals(persistedStatus),
                        "Response and persisted status differ"
                );

                require(
                        TRANSACTION_IDS.add(tx),
                        "Duplicate transaction ID"
                );

                JsonNode ledger = get(
                        client,
                        "/api/payments/" + tx + "/ledger"
                );

                require(
                        ledger.isArray(),
                        "Invalid ledger response"
                );

                ledgerCount = ledger.size();

                if ("SETTLED".equals(persistedStatus)) {

                    require(
                            ledgerCount == 2,
                            "Expected two ledger entries"
                    );

                    Set<String> types = new HashSet<>();

                    BigDecimal debitOpening = null;
                    BigDecimal creditOpening = null;

                    for (JsonNode entry : ledger) {

                        require(
                                LEDGER_IDS.add(
                                        uuid(entry, "ledgerEntryId")
                                ),
                                "Duplicate ledger entry ID"
                        );

                        require(
                                uuid(entry, "transactionId").equals(tx),
                                "Ledger transaction mismatch"
                        );

                        require(
                                money(entry, "amount")
                                        .compareTo(amount) == 0,
                                "Ledger amount mismatch"
                        );

                        require(
                                "INR".equals(
                                        entry.path("currency").asText()),
                                "Ledger currency mismatch"
                        );

                        String type =
                                entry.path("entryType").asText();

                        require(
                                types.add(type),
                                "Duplicate ledger type"
                        );

                        BigDecimal opening =
                                money(entry, "balanceBefore");

                        BigDecimal closing =
                                money(entry, "balanceAfter");

                        require(
                                opening.signum() >= 0
                                        && closing.signum() >= 0,
                                "Negative ledger balance"
                        );

                        if ("DEBIT".equals(type)) {

                            require(
                                    uuid(entry, "accountId")
                                            .equals(sender.id()),
                                    "Wrong debit account"
                            );

                            require(
                                    opening.subtract(amount)
                                            .compareTo(closing) == 0,
                                    "Invalid debit arithmetic"
                            );

                            require(
                                    debitChain.put(opening, closing)
                                            == null,
                                    "Repeated debit opening balance"
                            );

                            debitOpening = opening;

                        } else if ("CREDIT".equals(type)) {

                            require(
                                    uuid(entry, "accountId")
                                            .equals(receiver.id()),
                                    "Wrong credit account"
                            );

                            require(
                                    opening.add(amount)
                                            .compareTo(closing) == 0,
                                    "Invalid credit arithmetic"
                            );

                            require(
                                    creditChain.put(opening, closing)
                                            == null,
                                    "Repeated credit opening balance"
                            );

                            creditOpening = opening;

                        } else {

                            throw new IllegalStateException(
                                    "Unexpected ledger type"
                            );
                        }
                    }

                    require(
                            types.equals(Set.of("DEBIT", "CREDIT")),
                            "Incomplete ledger pair"
                    );

                    require(
                            pairedOpeningBalances.put(
                                    debitOpening, creditOpening
                            ) == null,
                            "Repeated ledger pair"
                    );

                    settled++;

                } else if ("REJECTED".equals(persistedStatus)) {

                    require(
                            ledgerCount == 0,
                            "Rejected payment has ledger entries"
                    );

                    rejected++;

                } else {

                    throw new IllegalStateException(
                            "Unexpected payment status"
                    );
                }

                consistent = true;

            } catch (Exception e) {

                error = error.isBlank()
                        ? e.toString()
                        : error + "; " + e;

                ledgerPass = false;
                missing++;

                System.err.println(error);
            }

            if ("SETTLED".equals(outcome)
                    && !"SETTLED".equals(persistedStatus)) {

                falseConfirmations++;
            }

            if (!consistent) {
                inconsistent++;
            }

            raw.write(String.format(
                    Locale.ROOT,
                    "%s,%d,%d,%s,%s,%s,%d,%s,%s,%s,"
                    + "%d,%b,%.6f,%s%n",
                    scenario,
                    clients,
                    repetition,
                    sample.payment().clientId(),
                    csv(transactionId),
                    amount.toPlainString(),
                    sample.httpStatus(),
                    csv(outcome),
                    csv(rejectionCode),
                    csv(persistedStatus),
                    ledgerCount,
                    consistent,
                    sample.latencyMs(),
                    csv(error)
            ));
        }

        raw.flush();

        BigDecimal expectedDebit = amount.multiply(
                BigDecimal.valueOf(settled)
        );

        Map<String, Account> expected = new TreeMap<>(before);

        expected.put(
                SENDER,
                new Account(
                        sender.id(),
                        sender.balance().subtract(expectedDebit),
                        sender.version() + settled
                )
        );

        expected.put(
                RECEIVER,
                new Account(
                        receiver.id(),
                        receiver.balance().add(expectedDebit),
                        receiver.version() + settled
                )
        );

        Map<String, Account> after = getAccounts(client);

        BigDecimal debitCursor = sender.balance();
        BigDecimal creditCursor = receiver.balance();

        for (int i = 0; i < settled; i++) {

            if (!creditCursor.equals(
                    pairedOpeningBalances.get(debitCursor))) {

                ledgerPass = false;
                break;
            }

            BigDecimal nextDebit = debitChain.get(debitCursor);
            BigDecimal nextCredit = creditChain.get(creditCursor);

            if (nextDebit == null || nextCredit == null) {

                ledgerPass = false;
                break;
            }

            debitCursor = nextDebit;
            creditCursor = nextCredit;
        }

        ledgerPass = ledgerPass
                && debitChain.size() == settled
                && creditChain.size() == settled
                && debitCursor.compareTo(
                        after.get(SENDER).balance()) == 0
                && creditCursor.compareTo(
                        after.get(RECEIVER).balance()) == 0;

        BigDecimal discrepancy =
                total(after).subtract(total(before));

        boolean nonNegative = after.values().stream()
                .allMatch(account ->
                        account.balance().signum() >= 0
                );

        boolean balancePass =
                expected.equals(after)
                && discrepancy.signum() == 0
                && nonNegative;

        int expectedRejections = clients - expectedSettlements;

        boolean businessPass =
                samples.size() == clients
                && settled == expectedSettlements
                && rejected == expectedRejections
                && missing == 0
                && inconsistent == 0
                && httpErrors == 0
                && falseConfirmations == 0;

        boolean pass =
                ledgerPass && balancePass && businessPass;

        List<Double> latencies = samples.stream()
                .map(Sample::latencyMs)
                .sorted()
                .toList();

        double mean = latencies.stream()
                .mapToDouble(Double::doubleValue)
                .average().orElseThrow();

        double p95 = latencies.get(
                (int) Math.ceil(latencies.size() * 0.95) - 1
        );

        summary.write(String.format(
                Locale.ROOT,
                "%s,%d,%d,%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,"
                + "%.6f,%.6f,%.6f,%s,%b,%b,%b,%b,%s%n",
                scenario,
                clients,
                repetition,
                amount.toPlainString(),
                samples.size(),
                expectedSettlements,
                settled,
                expectedRejections,
                rejected,
                missing,
                inconsistent,
                httpErrors,
                falseConfirmations,
                mean,
                p95,
                duration,
                discrepancy.toPlainString(),
                nonNegative,
                ledgerPass,
                balancePass,
                businessPass,
                pass ? "PASS" : "FAIL"
        ));

        summary.flush();

        System.out.printf(
                Locale.ROOT,
                "Expected settlements: %d%n"
                + "Actual settlements: %d%n"
                + "Expected rejections: %d%n"
                + "Actual rejections: %d%n"
                + "Missing or unverified: %d%n"
                + "Inconsistent responses: %d%n"
                + "False confirmations: %d%n"
                + "Mean: %.3f ms | P95: %.3f ms%n"
                + "Balance discrepancy: %s%n"
                + "Ledger: %s | Balances: %s%n"
                + "Business correctness: %s%n"
                + "Result: %s%n",
                expectedSettlements,
                settled,
                expectedRejections,
                rejected,
                missing,
                inconsistent,
                falseConfirmations,
                mean,
                p95,
                discrepancy.toPlainString(),
                ledgerPass ? "PASS" : "FAIL",
                balancePass ? "PASS" : "FAIL",
                businessPass ? "PASS" : "FAIL",
                pass ? "PASS" : "FAIL"
        );

        require(
                pass,
                "Reliability verification failed. Inspect CSV and database."
        );

        return new Result(
                samples.size(), settled, rejected
        );
    }

    private static Sample submit(
            HttpClient client,
            Payment payment
    ) {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/api/payments"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30))
                .POST(
                        HttpRequest.BodyPublishers.ofString(
                                payment.payload()
                        )
                )
                .build();

        long start = System.nanoTime();

        int status = -1;
        double latency = -1;

        try {

            HttpResponse<String> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            latency = (System.nanoTime() - start)
                    / 1_000_000.0;

            status = response.statusCode();

            return new Sample(
                    payment,
                    status,
                    JSON.readTree(response.body()),
                    latency,
                    ""
            );

        } catch (Exception e) {

            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            if (latency < 0) {
                latency = (System.nanoTime() - start)
                        / 1_000_000.0;
            }

            return new Sample(
                    payment,
                    status,
                    JSON.createObjectNode(),
                    latency,
                    e.toString()
            );
        }
    }

    private static void verifyPayment(
            JsonNode body,
            Payment payment,
            UUID transactionId
    ) {

        require(
                uuid(body, "transactionId").equals(transactionId),
                "Transaction ID mismatch"
        );

        require(
                uuid(body, "clientPaymentId")
                        .equals(payment.clientId()),
                "Client payment ID mismatch"
        );

        require(
                uuid(body, "senderAccountId")
                        .equals(payment.senderId()),
                "Sender mismatch"
        );

        require(
                uuid(body, "receiverAccountId")
                        .equals(payment.receiverId()),
                "Receiver mismatch"
        );

        require(
                money(body, "amount")
                        .compareTo(payment.amount()) == 0,
                "Payment amount mismatch"
        );

        require(
                "INR".equals(body.path("currency").asText()),
                "Unexpected currency"
        );

        require(
                body.hasNonNull("completedAt"),
                "Missing completion timestamp"
        );

        String status = body.path("status").asText();

        if ("SETTLED".equals(status)) {

            require(
                    body.path("rejectionCode").isMissingNode()
                            || body.path("rejectionCode").isNull(),
                    "Unexpected rejection code"
            );

        } else if ("REJECTED".equals(status)) {

            require(
                    "INSUFFICIENT_FUNDS".equals(
                            body.path("rejectionCode").asText()),
                    "Unexpected business rejection"
            );

        } else {

            throw new IllegalStateException(
                    "Unexpected payment status: " + status
            );
        }
    }

    private static Map<String, Account> getAccounts(
            HttpClient client
    ) throws Exception {

        JsonNode body = get(client, "/api/accounts");

        require(
                body.isArray() && body.size() == 4,
                "Unexpected benchmark account count"
        );

        Map<String, Account> accounts = new TreeMap<>();

        for (JsonNode row : body) {

            String vpa = row.path("vpa").asText();

            UUID id = uuid(row, "accountId");

            require(
                    id.equals(EXPECTED_IDS.get(vpa)),
                    "Incorrect benchmark account identity"
            );

            require(
                    "ACTIVE".equals(row.path("status").asText()),
                    "Inactive account"
            );

            require(
                    "INR".equals(row.path("currency").asText()),
                    "Unexpected account currency"
            );

            BigDecimal balance = money(row, "balance");

            require(balance.signum() >= 0, "Negative account balance");

            JsonNode version = row.path("version");

            require(
                    version.isIntegralNumber()
                            && version.canConvertToLong()
                            && version.asLong() >= 0,
                    "Invalid account version"
            );

            require(
                    accounts.put(
                            vpa,
                            new Account(id, balance, version.asLong())
                    ) == null,
                    "Duplicate account"
            );
        }

        require(
                accounts.keySet().equals(EXPECTED_IDS.keySet()),
                "Unexpected account set"
        );

        return accounts;
    }

    private static void verifyOpeningState(
            Map<String, Account> accounts,
            boolean smoke
    ) {

        requireAccount(
                accounts, SENDER,
                smoke ? "4964.00" : "4961.00",
                smoke ? 588 : 591
        );

        requireAccount(
                accounts, RECEIVER,
                smoke ? "1036.00" : "1039.00",
                smoke ? 588 : 591
        );

        requireAccount(
                accounts, "carol@paymesh", "2500.00", 0
        );

        requireAccount(
                accounts, "dave@paymesh", "500.00", 0
        );

        require(
                total(accounts).compareTo(
                        new BigDecimal("9000.00")) == 0,
                "Unexpected opening funds"
        );
    }

    private static void requireAccount(
            Map<String, Account> accounts,
            String vpa,
            String balance,
            long version
    ) {

        Account account = accounts.get(vpa);

        require(
                account.balance().compareTo(
                        new BigDecimal(balance)) == 0,
                "Unexpected opening balance: " + vpa
        );

        require(
                account.version() == version,
                "Unexpected opening version: " + vpa
        );
    }

    private static JsonNode get(
            HttpClient client,
            String endpoint
    ) throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + endpoint))
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build();

        HttpResponse<String> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        require(
                response.statusCode() == 200,
                "GET failed: " + endpoint
        );

        return JSON.readTree(response.body());
    }

    private static UUID uuid(JsonNode node, String field) {

        return UUID.fromString(
                node.path(field).asText()
        );
    }

    private static BigDecimal money(
            JsonNode node,
            String field
    ) {

        JsonNode value = node.path(field);

        require(
                value.isNumber(),
                "Invalid monetary field: " + field
        );

        return value.decimalValue().setScale(2);
    }

    private static BigDecimal total(
            Map<String, Account> accounts
    ) {

        return accounts.values().stream()
                .map(Account::balance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String csv(String value) {

        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static void require(
            boolean condition,
            String message
    ) {

        if (!condition) {

            throw new IllegalStateException(message);
        }
    }
}