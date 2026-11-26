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

public class PayMeshPaymentBenchmark {

    private static final String BASE_URL =
            "http://127.0.0.1:8081";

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

    private static final Map<String, BigDecimal> OPENING_BALANCES =
            Map.of(
                    "alice@paymesh", new BigDecimal("5000.00"),
                    "bob@paymesh", new BigDecimal("1000.00"),
                    "carol@paymesh", new BigDecimal("2500.00"),
                    "dave@paymesh", new BigDecimal("500.00")
            );

    private record Account(
            UUID id,
            BigDecimal balance,
            long version
    ) {}

    private record TimedResponse(
            int httpStatus,
            JsonNode body,
            double milliseconds
    ) {}

    public static void main(String[] args) throws Exception {

        String mode = System.getProperty("paymesh.mode", "smoke");

        require(
                mode.equals("smoke") || mode.equals("measured"),
                "Invalid benchmark mode"
        );

        boolean smoke = mode.equals("smoke");

        int warmup = smoke ? 0 : 10;
        int iterations = smoke ? 2 : 100;

        Path directory = Path.of(
                System.getProperty(
                        "paymesh.output",
                        "results/paymesh/settlement/" + mode
                )
        );

        Files.createDirectories(directory);

        String timestamp = LocalDateTime.now().format(
                DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")
        );

        Path rawFile = directory.resolve(
                "payment_raw_" + timestamp + ".csv"
        );

        Path summaryFile = directory.resolve(
                "payment_summary_" + timestamp + ".csv"
        );

        System.out.println("========================================");
        System.out.println(" PAYMESH PAYMENT SETTLEMENT BENCHMARK");
        System.out.println("========================================");
        System.out.println("Target: " + BASE_URL);
        System.out.println("Mode: " + mode);
        System.out.println("Java: " + System.getProperty("java.version"));
        System.out.println("Warm-up: " + warmup);
        System.out.println("Test iterations: " + iterations);

        List<Double> measured = new ArrayList<>();

        Set<UUID> transactionIds = new HashSet<>();
        Set<UUID> ledgerIds = new HashSet<>();

        try (HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .version(HttpClient.Version.HTTP_1_1)
                .build()) {

            Map<String, Account> initial = getAccounts(client);

            for (var entry : initial.entrySet()) {

                String vpa = entry.getKey();
                Account account = entry.getValue();

                require(
                        account.balance().compareTo(
                                OPENING_BALANCES.get(vpa)) == 0,
                        "Unexpected opening balance: " + vpa
                );

                if (smoke) {
                    require(
                            account.version() == 0,
                            "Smoke test requires unused benchmark accounts"
                    );
                }
            }

            require(
                    total(initial).compareTo(
                            new BigDecimal("9000.00")) == 0,
                    "Unexpected initial funds"
            );

            Map<String, Account> expected = new TreeMap<>(initial);

            try (BufferedWriter raw = Files.newBufferedWriter(
                    rawFile,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE)) {

                raw.write(
                        "iteration,phase,client_payment_id,"
                        + "transaction_id,sender_account_id,"
                        + "receiver_account_id,amount,http_status,"
                        + "status,settlement_ms,verification\n"
                );

                for (int i = 0; i < warmup + iterations; i++) {

                    String phase = smoke
                            ? "SMOKE"
                            : i < warmup ? "WARMUP" : "MEASURED";

                    String senderVpa = i % 2 == 0
                            ? "alice@paymesh" : "bob@paymesh";

                    String receiverVpa = i % 2 == 0
                            ? "bob@paymesh" : "alice@paymesh";

                    Account sender = expected.get(senderVpa);
                    Account receiver = expected.get(receiverVpa);

                    UUID clientPaymentId = UUID.randomUUID();

                    System.out.printf(
                            "%n[%s %03d] Client payment ID: %s%n",
                            phase, i + 1, clientPaymentId
                    );

                    Map<String, Object> payload = Map.of(
                            "clientPaymentId", clientPaymentId,
                            "senderAccountId", sender.id(),
                            "receiverAccountId", receiver.id(),
                            "amount", AMOUNT,
                            "currency", "INR"
                    );

                    TimedResponse result = request(
                            client, "POST", "/api/payments", payload
                    );

                    String status = result.body()
                            .path("status").asText("UNKNOWN");

                    String txText = result.body()
                            .path("transactionId").asText("");

                    try {

                        require(
                                result.httpStatus() == 200,
                                "Unexpected HTTP status: "
                                        + result.httpStatus()
                        );

                        UUID transactionId = verifyPayment(
                                result.body(),
                                clientPaymentId,
                                sender.id(),
                                receiver.id()
                        );

                        require(
                                transactionIds.add(transactionId),
                                "Duplicate transaction ID"
                        );

                        JsonNode persisted = get(
                                client,
                                "/api/payments/" + transactionId
                        );

                        require(
                                transactionId.equals(verifyPayment(
                                        persisted,
                                        clientPaymentId,
                                        sender.id(),
                                        receiver.id()
                                )),
                                "Persisted transaction ID mismatch"
                        );

                        JsonNode ledger = get(
                                client,
                                "/api/payments/"
                                        + transactionId + "/ledger"
                        );

                        require(
                                ledger.isArray() && ledger.size() == 2,
                                "Expected exactly two ledger entries"
                        );

                        Set<String> entryTypes = new HashSet<>();

                        for (JsonNode entry : ledger) {

                            UUID ledgerId = uuid(
                                    entry, "ledgerEntryId"
                            );

                            require(
                                    ledgerIds.add(ledgerId),
                                    "Duplicate ledger entry ID"
                            );

                            require(
                                    uuid(entry, "transactionId")
                                            .equals(transactionId),
                                    "Ledger transaction mismatch"
                            );

                            require(
                                    money(entry, "amount")
                                            .compareTo(AMOUNT) == 0,
                                    "Ledger amount mismatch"
                            );

                            require(
                                    "INR".equals(
                                            entry.path("currency").asText()),
                                    "Ledger currency mismatch"
                            );

                            String type = entry.path("entryType").asText();

                            require(
                                    entryTypes.add(type),
                                    "Duplicate ledger entry type"
                            );

                            Account target;
                            BigDecimal after;

                            if ("DEBIT".equals(type)) {

                                target = sender;
                                after = sender.balance().subtract(AMOUNT);

                            } else if ("CREDIT".equals(type)) {

                                target = receiver;
                                after = receiver.balance().add(AMOUNT);

                            } else {

                                throw new IllegalStateException(
                                        "Invalid ledger entry type"
                                );
                            }

                            require(
                                    uuid(entry, "accountId")
                                            .equals(target.id()),
                                    "Ledger account mismatch"
                            );

                            require(
                                    money(entry, "balanceBefore")
                                            .compareTo(target.balance()) == 0,
                                    "Ledger opening balance mismatch"
                            );

                            require(
                                    money(entry, "balanceAfter")
                                            .compareTo(after) == 0,
                                    "Ledger closing balance mismatch"
                            );
                        }

                        require(
                                entryTypes.equals(Set.of("DEBIT", "CREDIT")),
                                "Incomplete double-entry ledger"
                        );

                        expected.put(
                                senderVpa,
                                new Account(
                                        sender.id(),
                                        sender.balance().subtract(AMOUNT),
                                        sender.version() + 1
                                )
                        );

                        expected.put(
                                receiverVpa,
                                new Account(
                                        receiver.id(),
                                        receiver.balance().add(AMOUNT),
                                        receiver.version() + 1
                                )
                        );

                        Map<String, Account> actual =
                                getAccounts(client);

                        require(
                                expected.equals(actual),
                                "Account balance or version mismatch"
                        );

                        require(
                                total(actual).compareTo(total(initial)) == 0,
                                "Fund conservation failure"
                        );

                    } catch (Exception e) {

                        writeRaw(
                                raw, i + 1, phase, clientPaymentId,
                                txText, sender.id(), receiver.id(),
                                result, status, "FAIL"
                        );

                        throw e;
                    }

                    writeRaw(
                            raw, i + 1, phase, clientPaymentId,
                            txText, sender.id(), receiver.id(),
                            result, status, "PASS"
                    );

                    if (smoke || i >= warmup) {
                        measured.add(result.milliseconds());
                    }

                    System.out.printf(
                            Locale.ROOT,
                            "Settlement: %.3f ms | Ledger: PASS "
                            + "| Accounts: PASS%n",
                            result.milliseconds()
                    );
                }
            }

            Map<String, Account> finalAccounts = getAccounts(client);

            for (String vpa : initial.keySet()) {

                require(
                        initial.get(vpa).balance().compareTo(
                                finalAccounts.get(vpa).balance()) == 0,
                        "Final balance mismatch: " + vpa
                );
            }

            require(
                    transactionIds.size() == warmup + iterations,
                    "Unexpected transaction count"
            );

            require(
                    ledgerIds.size() == 2 * (warmup + iterations),
                    "Unexpected ledger entry count"
            );

            summarize(summaryFile, measured, smoke);

            System.out.println("\n========================================");
            System.out.println(" PAYMENT BENCHMARK RESULTS");
            System.out.println("========================================");

            System.out.println(
                    "Verified settlements: " + transactionIds.size()
            );

            System.out.println(
                    "Verified ledger entries: " + ledgerIds.size()
            );

            System.out.println("Initial funds: " + total(initial));

            System.out.println("Final funds: " + total(finalAccounts));

            System.out.println(
                    "Balance discrepancy: "
                            + total(finalAccounts).subtract(total(initial))
            );

            System.out.println("Financial integrity: PASS");
            System.out.println("Raw CSV: " + rawFile.toAbsolutePath());
            System.out.println("Summary CSV: " + summaryFile.toAbsolutePath());

            System.out.println("\nPAYMENT BENCHMARK COMPLETED SUCCESSFULLY");
        }
    }

    private static UUID verifyPayment(
            JsonNode payment,
            UUID clientId,
            UUID senderId,
            UUID receiverId
    ) {

        require(
                "SETTLED".equals(payment.path("status").asText()),
                "Payment not settled: " + payment
        );

        require(
                uuid(payment, "clientPaymentId").equals(clientId),
                "Client payment ID mismatch"
        );

        require(
                uuid(payment, "senderAccountId").equals(senderId),
                "Sender mismatch"
        );

        require(
                uuid(payment, "receiverAccountId").equals(receiverId),
                "Receiver mismatch"
        );

        require(
                money(payment, "amount").compareTo(AMOUNT) == 0,
                "Payment amount mismatch"
        );

        require(
                "INR".equals(payment.path("currency").asText()),
                "Payment currency mismatch"
        );

        require(
                payment.path("rejectionCode").isNull()
                        || payment.path("rejectionCode").isMissingNode(),
                "Unexpected rejection code"
        );

        require(
                payment.hasNonNull("completedAt"),
                "Missing settlement completion timestamp"
        );

        return uuid(payment, "transactionId");
    }

    private static Map<String, Account> getAccounts(
            HttpClient client
    ) throws Exception {

        JsonNode response = get(client, "/api/accounts");

        require(
                response.isArray() && response.size() == 4,
                "Expected exactly four benchmark accounts"
        );

        Map<String, Account> accounts = new TreeMap<>();

        for (JsonNode row : response) {

            String vpa = row.path("vpa").asText();

            UUID id = uuid(row, "accountId");

            require(
                    id.equals(EXPECTED_IDS.get(vpa)),
                    "Benchmark account identity mismatch: " + vpa
            );

            require(
                    "ACTIVE".equals(row.path("status").asText()),
                    "Inactive benchmark account"
            );

            require(
                    "INR".equals(row.path("currency").asText()),
                    "Invalid account currency"
            );

            BigDecimal balance = money(row, "balance");

            require(
                    balance.signum() >= 0,
                    "Negative account balance"
            );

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

    private static TimedResponse request(
            HttpClient client,
            String method,
            String endpoint,
            Object payload
    ) throws Exception {

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + endpoint))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json");

        if ("GET".equals(method)) {

            builder.GET();

        } else {

            builder.header("Content-Type", "application/json");

            builder.POST(
                    HttpRequest.BodyPublishers.ofString(
                            JSON.writeValueAsString(payload)
                    )
            );
        }

        HttpRequest request = builder.build();

        long start = System.nanoTime();

        HttpResponse<String> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        double elapsed =
                (System.nanoTime() - start) / 1_000_000.0;

        return new TimedResponse(
                response.statusCode(),
                JSON.readTree(response.body()),
                elapsed
        );
    }

    private static JsonNode get(
            HttpClient client,
            String endpoint
    ) throws Exception {

        TimedResponse response = request(
                client, "GET", endpoint, null
        );

        require(
                response.httpStatus() == 200,
                "GET failed: " + endpoint
        );

        return response.body();
    }

    private static void writeRaw(
            BufferedWriter raw,
            int iteration,
            String phase,
            UUID clientId,
            String transactionId,
            UUID sender,
            UUID receiver,
            TimedResponse response,
            String status,
            String verification
    ) throws Exception {

        raw.write(String.format(
                Locale.ROOT,
                "%d,%s,%s,%s,%s,%s,%s,%d,%s,%.6f,%s%n",
                iteration,
                phase,
                clientId,
                transactionId,
                sender,
                receiver,
                AMOUNT.toPlainString(),
                response.httpStatus(),
                status,
                response.milliseconds(),
                verification
        ));

        raw.flush();
    }

    private static void summarize(
            Path file,
            List<Double> values,
            boolean smoke
    ) throws Exception {

        List<Double> sorted = new ArrayList<>(values);

        Collections.sort(sorted);

        double mean = sorted.stream()
                .mapToDouble(Double::doubleValue)
                .average().orElseThrow();

        double variance = sorted.stream()
                .mapToDouble(v -> Math.pow(v - mean, 2))
                .average().orElseThrow();

        double stddev = Math.sqrt(variance);

        double p50 = percentile(sorted, 0.50);
        double p95 = percentile(sorted, 0.95);
        double p99 = percentile(sorted, 0.99);

        try (BufferedWriter writer = Files.newBufferedWriter(
                file,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {

            writer.write(
                    "operation,samples,mean_ms,min_ms,max_ms,"
                    + "stddev_ms,p50_ms,p95_ms,p99_ms\n"
            );

            writer.write(String.format(
                    Locale.ROOT,
                    "%s,%d,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f%n",
                    smoke ? "Smoke Settlement" : "Atomic Settlement API",
                    sorted.size(),
                    mean,
                    sorted.getFirst(),
                    sorted.getLast(),
                    stddev,
                    p50,
                    p95,
                    p99
            ));
        }

        System.out.printf(
                Locale.ROOT,
                "%nSamples: %d%nMean: %.3f ms%n"
                        + "P50: %.3f ms%nP95: %.3f ms%nP99: %.3f ms%n",
                sorted.size(), mean, p50, p95, p99
        );
    }

    private static double percentile(
            List<Double> sorted,
            double p
    ) {

        int index = (int) Math.ceil(p * sorted.size()) - 1;

        return sorted.get(Math.max(0, index));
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

    private static void require(
            boolean condition,
            String message
    ) {

        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}