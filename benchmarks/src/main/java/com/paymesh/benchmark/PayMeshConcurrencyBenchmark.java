package com.paymesh.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;

import java.io.BufferedWriter;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

public class PayMeshConcurrencyBenchmark {

    private static final String BASE_URL =
            "http://127.0.0.1:8081";

    private static final String SENDER = "alice@paymesh";
    private static final String RECEIVER = "bob@paymesh";

    private static final BigDecimal AMOUNT =
            new BigDecimal("1.00");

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

    private record Sample(
            int clientId,
            int httpStatus,
            String outcome,
            String transactionId,
            boolean responseValid,
            double latencyMs
    ) {}

    private record Batch(
            List<Sample> samples,
            double durationSeconds
    ) {}

    public static void main(String[] args) throws Exception {

        String mode = System.getProperty(
                "paymesh.mode", "smoke"
        );

        require(
                Set.of("smoke", "full").contains(mode),
                "Invalid benchmark mode"
        );

        boolean smoke = mode.equals("smoke");

        int[] levels = smoke
                ? new int[]{3}
                : new int[]{3, 10, 25, 50, 100, 250, 500};

        int repetitions = smoke ? 1 : 5;

        Path directory = Path.of(
                System.getProperty(
                        "paymesh.output",
                        "results/paymesh/concurrency/" + mode
                )
        );

        Files.createDirectories(directory);

        String timestamp = LocalDateTime.now().format(
                DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")
        );

        Path rawFile = directory.resolve(
                "concurrency_raw_" + timestamp + ".csv"
        );

        Path summaryFile = directory.resolve(
                "concurrency_summary_" + timestamp + ".csv"
        );

        Set<UUID> transactionIds = new HashSet<>();
        Set<UUID> ledgerIds = new HashSet<>();

        int totalSubmissions = 0;
        int totalSettlements = 0;
        int totalReplays = 0;
        int totalBatches = 0;

        System.out.println("========================================");
        System.out.println(" PAYMESH CONCURRENT IDEMPOTENCY TEST");
        System.out.println("========================================");
        System.out.println("Target: " + BASE_URL);
        System.out.println("Mode: " + mode);
        System.out.println("Java: " + System.getProperty("java.version"));
        System.out.println("Concurrency: " + Arrays.toString(levels));
        System.out.println("Repetitions: " + repetitions);

        try (
                HttpClient client = HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .version(HttpClient.Version.HTTP_1_1)
                        .build()
        ) {

            Map<String, Account> initial = getAccounts(client);

            verifyOpeningState(initial, smoke);

            BigDecimal initialFunds = total(initial);

            try (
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

                raw.write(
                        "concurrency,repetition,client_id,"
                        + "client_payment_id,http_status,outcome,"
                        + "transaction_id,response_valid,latency_ms\n"
                );

                summary.write(
                        "concurrency,repetition,submissions,"
                        + "valid_responses,unique_response_transactions,"
                        + "verified_settlements,verified_replays,"
                        + "unexpected_responses,duration_seconds,"
                        + "requests_per_second,mean_ms,p50_ms,"
                        + "p95_ms,p99_ms,ledger_pass,balance_pass,"
                        + "result\n"
                );

                for (int concurrency : levels) {

                    for (int repetition = 1;
                         repetition <= repetitions;
                         repetition++) {

                        Map<String, Account> before =
                                getAccounts(client);

                        Account sender = before.get(SENDER);
                        Account receiver = before.get(RECEIVER);

                        require(
                                sender.balance().compareTo(AMOUNT) >= 0,
                                "Insufficient benchmark funds"
                        );

                        UUID clientPaymentId = UUID.randomUUID();

                        String payload = JSON.writeValueAsString(
                                Map.of(
                                        "clientPaymentId", clientPaymentId,
                                        "senderAccountId", sender.id(),
                                        "receiverAccountId", receiver.id(),
                                        "amount", AMOUNT,
                                        "currency", "INR"
                                )
                        );

                        System.out.printf(
                                "%n[%d clients | Run %d/%d]%n",
                                concurrency, repetition, repetitions
                        );

                        System.out.println(
                                "Client payment ID: " + clientPaymentId
                        );

                        Batch batch = runBatch(
                                client,
                                concurrency,
                                payload,
                                clientPaymentId,
                                sender.id(),
                                receiver.id()
                        );

                        List<Sample> samples = batch.samples();

                        Set<String> responseTransactions =
                                new HashSet<>();

                        long validResponses = 0;

                        for (Sample sample : samples) {

                            if (sample.responseValid()) {

                                validResponses++;

                                responseTransactions.add(
                                        sample.transactionId()
                                );
                            }

                            raw.write(String.format(
                                    Locale.ROOT,
                                    "%d,%d,%d,%s,%d,%s,%s,%b,%.6f%n",
                                    concurrency,
                                    repetition,
                                    sample.clientId(),
                                    clientPaymentId,
                                    sample.httpStatus(),
                                    csv(sample.outcome()),
                                    csv(sample.transactionId()),
                                    sample.responseValid(),
                                    sample.latencyMs()
                            ));
                        }

                        raw.flush();

                        long unexpected =
                                samples.size() - validResponses;

                        boolean responsePass =
                                samples.size() == concurrency
                                && validResponses == concurrency
                                && responseTransactions.size() == 1;

                        boolean ledgerPass = false;
                        boolean balancePass = false;
                        boolean pass = false;

                        int verifiedSettlements = 0;
                        int verifiedReplays = 0;

                        String failure = "";

                        try {

                            require(
                                    responsePass,
                                    "Inconsistent duplicate responses"
                            );

                            UUID transactionId = UUID.fromString(
                                    responseTransactions.iterator().next()
                            );

                            require(
                                    transactionIds.add(transactionId),
                                    "Transaction reused across batches"
                            );

                            JsonNode payment = get(
                                    client,
                                    "/api/payments/" + transactionId
                            );

                            require(
                                    verifyPayment(
                                            payment,
                                            clientPaymentId,
                                            sender.id(),
                                            receiver.id()
                                    ).equals(transactionId),
                                    "Persisted payment mismatch"
                            );

                            verifyLedger(
                                    client,
                                    transactionId,
                                    sender,
                                    receiver,
                                    ledgerIds
                            );

                            ledgerPass = true;

                            Map<String, Account> expected =
                                    new TreeMap<>(before);

                            expected.put(
                                    SENDER,
                                    new Account(
                                            sender.id(),
                                            sender.balance().subtract(AMOUNT),
                                            sender.version() + 1
                                    )
                            );

                            expected.put(
                                    RECEIVER,
                                    new Account(
                                            receiver.id(),
                                            receiver.balance().add(AMOUNT),
                                            receiver.version() + 1
                                    )
                            );

                            Map<String, Account> after =
                                    getAccounts(client);

                            require(
                                    expected.equals(after),
                                    "Unexpected balance or version change"
                            );

                            require(
                                    total(after).compareTo(initialFunds) == 0,
                                    "Fund conservation failure"
                            );

                            balancePass = true;

                            verifiedSettlements = 1;
                            verifiedReplays = concurrency - 1;

                            pass = true;

                        } catch (Exception e) {

                            failure = e.toString();

                            System.err.println(failure);
                        }

                        List<Double> latencies = samples.stream()
                                .map(Sample::latencyMs)
                                .sorted()
                                .toList();

                        double mean = latencies.stream()
                                .mapToDouble(Double::doubleValue)
                                .average().orElseThrow();

                        double p50 = percentile(latencies, 0.50);
                        double p95 = percentile(latencies, 0.95);
                        double p99 = percentile(latencies, 0.99);

                        double throughput = samples.size()
                                / batch.durationSeconds();

                        summary.write(String.format(
                                Locale.ROOT,
                                "%d,%d,%d,%d,%d,%d,%d,%d,"
                                + "%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,"
                                + "%b,%b,%s%n",
                                concurrency,
                                repetition,
                                samples.size(),
                                validResponses,
                                responseTransactions.size(),
                                verifiedSettlements,
                                verifiedReplays,
                                unexpected,
                                batch.durationSeconds(),
                                throughput,
                                mean,
                                p50,
                                p95,
                                p99,
                                ledgerPass,
                                balancePass,
                                pass ? "PASS" : "FAIL"
                        ));

                        summary.flush();

                        System.out.printf(
                                Locale.ROOT,
                                "Valid responses: %d/%d%n"
                                + "Unique response transactions: %d%n"
                                + "Verified settlements: %d%n"
                                + "Verified replays: %d%n"
                                + "Unexpected responses: %d%n"
                                + "Throughput: %.2f req/s%n"
                                + "Mean: %.3f ms%n"
                                + "P95: %.3f ms%n"
                                + "P99: %.3f ms%n"
                                + "Ledger: %s%n"
                                + "Balances: %s%n"
                                + "Result: %s%n",
                                validResponses,
                                concurrency,
                                responseTransactions.size(),
                                verifiedSettlements,
                                verifiedReplays,
                                unexpected,
                                throughput,
                                mean,
                                p95,
                                p99,
                                ledgerPass ? "PASS" : "FAIL",
                                balancePass ? "PASS" : "FAIL",
                                pass ? "PASS" : "FAIL"
                        );

                        require(
                                pass,
                                "Benchmark stopped: " + failure
                        );

                        totalSubmissions += samples.size();
                        totalSettlements += verifiedSettlements;
                        totalReplays += verifiedReplays;
                        totalBatches++;

                        Thread.sleep(250);
                    }
                }
            }

            Map<String, Account> finalAccounts =
                    getAccounts(client);

            Map<String, Account> expectedFinal =
                    new TreeMap<>(initial);

            BigDecimal totalAmount = AMOUNT.multiply(
                    BigDecimal.valueOf(totalSettlements)
            );

            Account originalSender = initial.get(SENDER);
            Account originalReceiver = initial.get(RECEIVER);

            expectedFinal.put(
                    SENDER,
                    new Account(
                            originalSender.id(),
                            originalSender.balance().subtract(totalAmount),
                            originalSender.version() + totalSettlements
                    )
            );

            expectedFinal.put(
                    RECEIVER,
                    new Account(
                            originalReceiver.id(),
                            originalReceiver.balance().add(totalAmount),
                            originalReceiver.version() + totalSettlements
                    )
            );

            require(
                    finalAccounts.equals(expectedFinal),
                    "Final account verification failed"
            );

            require(
                    total(finalAccounts).compareTo(initialFunds) == 0,
                    "Final fund conservation failure"
            );

            require(
                    transactionIds.size() == totalSettlements,
                    "Final transaction count mismatch"
            );

            require(
                    ledgerIds.size() == totalSettlements * 2,
                    "Final ledger count mismatch"
            );

            require(
                    totalBatches == (smoke ? 1 : 35),
                    "Unexpected completed batch count"
            );

            require(
                    totalSubmissions == (smoke ? 3 : 4690),
                    "Unexpected submission count"
            );

            require(
                    totalReplays == totalSubmissions - totalSettlements,
                    "Replay count mismatch"
            );

            System.out.println("\n========================================");
            System.out.println(" FINAL CONCURRENCY REPORT");
            System.out.println("========================================");

            System.out.println("Verified batches: " + totalBatches);
            System.out.println("Total submissions: " + totalSubmissions);
            System.out.println("Verified settlements: " + totalSettlements);
            System.out.println("Verified replays: " + totalReplays);
            System.out.println("Verified ledger entries: " + ledgerIds.size());
            System.out.println("Duplicate debits detected: 0");
            System.out.println("Unexpected responses: 0");
            System.out.println("Initial funds: " + initialFunds);
            System.out.println("Final funds: " + total(finalAccounts));

            System.out.println(
                    "Balance discrepancy: "
                    + total(finalAccounts).subtract(initialFunds)
            );

            System.out.println("Financial integrity: PASS");

            finalAccounts.forEach(
                    (vpa, account) -> System.out.println(
                            vpa + ": " + account.balance()
                            + " | version=" + account.version()
                    )
            );

            System.out.println("Raw CSV: " + rawFile.toAbsolutePath());
            System.out.println("Summary CSV: " + summaryFile.toAbsolutePath());

            System.out.println(
                    "\nCONCURRENCY BENCHMARK COMPLETED SUCCESSFULLY"
            );
        }
    }

    private static Batch runBatch(
            HttpClient client,
            int concurrency,
            String payload,
            UUID clientPaymentId,
            UUID senderId,
            UUID receiverId
    ) throws Exception {

        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<Sample>> futures = new ArrayList<>();
        List<Sample> samples = new ArrayList<>();

        try (ExecutorService executor =
                     Executors.newVirtualThreadPerTaskExecutor()) {

            try {

                for (int i = 1; i <= concurrency; i++) {

                    final int id = i;

                    futures.add(executor.submit(() -> {

                        ready.countDown();
                        startGate.await();

                        return submit(
                                client,
                                id,
                                payload,
                                clientPaymentId,
                                senderId,
                                receiverId
                        );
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

                double duration =
                        (System.nanoTime() - start)
                                / 1_000_000_000.0;

                samples.sort(
                        Comparator.comparingInt(Sample::clientId)
                );

                return new Batch(samples, duration);

            } finally {

                startGate.countDown();

                executor.shutdownNow();
            }
        }
    }

    private static Sample submit(
            HttpClient client,
            int clientId,
            String payload,
            UUID clientPaymentId,
            UUID senderId,
            UUID receiverId
    ) {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/api/payments"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();

        long start = System.nanoTime();

        int status = -1;
        double latency = -1;

        try {

            HttpResponse<String> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            latency = (System.nanoTime() - start) / 1_000_000.0;

            status = response.statusCode();

            if (status != 200) {

                return new Sample(
                        clientId,
                        status,
                        "HTTP_ERROR",
                        "",
                        false,
                        latency
                );
            }

            JsonNode body = JSON.readTree(response.body());

            String outcome = body.path("status").asText("UNKNOWN");

            UUID transactionId = verifyPayment(
                    body,
                    clientPaymentId,
                    senderId,
                    receiverId
            );

            return new Sample(
                    clientId,
                    status,
                    outcome,
                    transactionId.toString(),
                    true,
                    latency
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
                    clientId,
                    status,
                    "ERROR: " + e.getClass().getSimpleName(),
                    "",
                    false,
                    latency
            );
        }
    }

    private static UUID verifyPayment(
            JsonNode body,
            UUID clientPaymentId,
            UUID senderId,
            UUID receiverId
    ) {

        require(
                "SETTLED".equals(body.path("status").asText()),
                "Payment not settled"
        );

        require(
                uuid(body, "clientPaymentId").equals(clientPaymentId),
                "Client payment ID mismatch"
        );

        require(
                uuid(body, "senderAccountId").equals(senderId),
                "Sender mismatch"
        );

        require(
                uuid(body, "receiverAccountId").equals(receiverId),
                "Receiver mismatch"
        );

        require(
                money(body, "amount").compareTo(AMOUNT) == 0,
                "Payment amount mismatch"
        );

        require(
                "INR".equals(body.path("currency").asText()),
                "Payment currency mismatch"
        );

        require(
                body.path("rejectionCode").isNull()
                        || body.path("rejectionCode").isMissingNode(),
                "Unexpected rejection code"
        );

        require(
                body.hasNonNull("completedAt"),
                "Missing completion timestamp"
        );

        return uuid(body, "transactionId");
    }

    private static void verifyLedger(
            HttpClient client,
            UUID transactionId,
            Account sender,
            Account receiver,
            Set<UUID> ledgerIds
    ) throws Exception {

        JsonNode ledger = get(
                client,
                "/api/payments/" + transactionId + "/ledger"
        );

        require(
                ledger.isArray() && ledger.size() == 2,
                "Expected exactly two ledger entries"
        );

        Set<String> types = new HashSet<>();

        for (JsonNode entry : ledger) {

            require(
                    ledgerIds.add(uuid(entry, "ledgerEntryId")),
                    "Duplicate ledger entry identifier"
            );

            require(
                    uuid(entry, "transactionId").equals(transactionId),
                    "Ledger transaction mismatch"
            );

            require(
                    money(entry, "amount").compareTo(AMOUNT) == 0,
                    "Ledger amount mismatch"
            );

            require(
                    "INR".equals(entry.path("currency").asText()),
                    "Ledger currency mismatch"
            );

            String type = entry.path("entryType").asText();

            require(types.add(type), "Duplicate ledger entry type");

            Account expected;
            BigDecimal closingBalance;

            if ("DEBIT".equals(type)) {

                expected = sender;

                closingBalance = sender.balance().subtract(AMOUNT);

            } else if ("CREDIT".equals(type)) {

                expected = receiver;

                closingBalance = receiver.balance().add(AMOUNT);

            } else {

                throw new IllegalStateException(
                        "Invalid ledger type"
                );
            }

            require(
                    uuid(entry, "accountId").equals(expected.id()),
                    "Ledger account mismatch"
            );

            require(
                    money(entry, "balanceBefore")
                            .compareTo(expected.balance()) == 0,
                    "Ledger opening balance mismatch"
            );

            require(
                    money(entry, "balanceAfter")
                            .compareTo(closingBalance) == 0,
                    "Ledger closing balance mismatch"
            );
        }

        require(
                types.equals(Set.of("DEBIT", "CREDIT")),
                "Incomplete double-entry ledger"
        );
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
                    "Incorrect benchmark account identity: " + vpa
            );

            require(
                    "ACTIVE".equals(row.path("status").asText()),
                    "Inactive benchmark account"
            );

            require(
                    "INR".equals(row.path("currency").asText()),
                    "Unexpected account currency"
            );

            BigDecimal balance = money(row, "balance");

            require(balance.signum() >= 0, "Negative balance");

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
                            new Account(
                                    id, balance, version.asLong()
                            )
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
                smoke ? "5000.00" : "4999.00",
                smoke ? 552 : 553
        );

        requireAccount(
                accounts, RECEIVER,
                smoke ? "1000.00" : "1001.00",
                smoke ? 552 : 553
        );

        requireAccount(
                accounts, "carol@paymesh", "2500.00", 0
        );

        requireAccount(
                accounts, "dave@paymesh", "500.00", 0
        );

        require(
                total(accounts).compareTo(
                        new BigDecimal("9000.00")
                ) == 0,
                "Unexpected opening funds"
        );
    }

    private static void requireAccount(
            Map<String, Account> accounts,
            String vpa,
            String expectedBalance,
            long expectedVersion
    ) {

        Account account = accounts.get(vpa);

        require(
                account.balance().compareTo(
                        new BigDecimal(expectedBalance)
                ) == 0,
                "Unexpected opening balance: " + vpa
        );

        require(
                account.version() == expectedVersion,
                "Unexpected opening version: " + vpa
        );
    }

    private static JsonNode get(
            HttpClient client,
            String endpoint
    ) throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + endpoint))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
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

        return UUID.fromString(node.path(field).asText());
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

    private static double percentile(
            List<Double> sorted,
            double percentile
    ) {

        int index =
                (int) Math.ceil(percentile * sorted.size()) - 1;

        return sorted.get(Math.max(0, index));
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