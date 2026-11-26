package com.paymesh.benchmark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedWriter;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

public class PayMeshReadBenchmark {

    private static final String BASE_URL =
        "http://127.0.0.1:8081";

    private static final String ENDPOINT =
            "/api/accounts";

    private static final int[] CONCURRENCY_LEVELS =
        Arrays.stream(
                System.getProperty(
                        "paymesh.clients",
                        "1,5,10,25,50,100"
                ).split(",")
        ).mapToInt(Integer::parseInt).toArray();

private static final int TOTAL_REQUESTS =
        Integer.getInteger("paymesh.requests", 1000);

private static final int WARMUP_REQUESTS =
        Integer.getInteger("paymesh.warmup", 100);

    private static final ObjectMapper JSON =
            new ObjectMapper();

    private static final Set<String> EXPECTED_ACCOUNTS =
        Set.of("alice@paymesh", "bob@paymesh",
               "carol@paymesh", "dave@paymesh");

    private static final HttpRequest REQUEST =
            HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + ENDPOINT))
                    .timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/json")
                    .GET()
                    .build();

    private record Sample(
            int requestId,
            int statusCode,
            double latencyMs,
            boolean success
    ) {}

    private record BatchResult(
            List<Sample> samples,
            double durationSeconds
    ) {}

    public static void main(String[] args) throws Exception {

        System.out.println("========================================");
        System.out.println(" PAYMESH CONCURRENT LOAD BENCHMARK");
        System.out.println("========================================");
        System.out.println("Target: " + BASE_URL + ENDPOINT);
        System.out.println("Java: " + System.getProperty("java.version"));
        System.out.println("Requests per level: " + TOTAL_REQUESTS);

        Path outputDir = Path.of(
        System.getProperty(
                "paymesh.output",
                "results/paymesh/read"
        )
);
        Files.createDirectories(outputDir);

        String timestamp = LocalDateTime.now().format(
                DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")
        );

        Path rawFile = outputDir.resolve(
                "load_raw_" + timestamp + ".csv"
        );

        Path summaryFile = outputDir.resolve(
                "load_summary_" + timestamp + ".csv"
        );

        try (HttpClient client = HttpClient.newBuilder()
                     .connectTimeout(Duration.ofSeconds(10))
                     .version(HttpClient.Version.HTTP_1_1)
                     .build();

             BufferedWriter raw =
                     Files.newBufferedWriter(rawFile);

             BufferedWriter summary =
                     Files.newBufferedWriter(summaryFile)) {

            Sample preflight = sendRequest(client, 0);

            if (!preflight.success()) {
                throw new IllegalStateException(
                        "Preflight failed. Verify the backend."
                );
            }

            raw.write(
                    "concurrency,request_id,http_status,"
                    + "latency_ms,success\n"
            );

            summary.write(
                    "concurrency,total_requests,successful_requests,"
                    + "failed_requests,duration_seconds,"
                    + "requests_per_second,successful_requests_per_second,"
                    + "success_rate_pct,mean_ms,min_ms,max_ms,"
                    + "stddev_ms,p50_ms,p95_ms,p99_ms\n"
            );

            for (int concurrency : CONCURRENCY_LEVELS) {

                System.out.println("\n----------------------------------------");
                System.out.println(
                        "Concurrent clients: " + concurrency
                );

                System.out.println("Running warm-up...");

                BatchResult warmup = runBatch(
                        client, concurrency, WARMUP_REQUESTS
                );

                long warmupFailures = warmup.samples()
                        .stream()
                        .filter(s -> !s.success())
                        .count();

                System.out.println(
                        "Warm-up failures: " + warmupFailures
                );

                System.out.println("Running measured workload...");

                BatchResult result = runBatch(
                        client, concurrency, TOTAL_REQUESTS
                );

                for (Sample sample : result.samples()) {

                    raw.write(String.format(
                            Locale.ROOT,
                            "%d,%d,%d,%.6f,%b%n",
                            concurrency,
                            sample.requestId(),
                            sample.statusCode(),
                            sample.latencyMs(),
                            sample.success()
                    ));
                }

                report(concurrency, result, summary);

                raw.flush();
                summary.flush();

                // Short interval between load levels.
                Thread.sleep(2000);
            }
        }

        System.out.println("\n========================================");
        System.out.println(" LOAD BENCHMARK COMPLETED");
        System.out.println("========================================");

        System.out.println("Raw results: "
                + rawFile.toAbsolutePath());

        System.out.println("Summary: "
                + summaryFile.toAbsolutePath());
    }

    private static Sample sendRequest(
            HttpClient client, int requestId
    ) {

        long start = System.nanoTime();

        try {

            HttpResponse<String> response = client.send(
                    REQUEST,
                    HttpResponse.BodyHandlers.ofString()
            );

            double latency =
                    (System.nanoTime() - start) / 1_000_000.0;

            boolean success = false;

            if (response.statusCode() == 200) {

                try {

                    JsonNode body =
                            JSON.readTree(response.body());

                    Set<String> accounts = new HashSet<>();

                    if (body != null && body.isArray()) {

                        for (JsonNode account : body) {

                            accounts.add(
                                    account.path("vpa").asText()
                            );
                        }

                        success = body.size() == 4
                                && accounts.equals(EXPECTED_ACCOUNTS);
                    }

                } catch (Exception ignored) {
                    // Invalid response body counts as a failure.
                }
            }

            return new Sample(
                    requestId,
                    response.statusCode(),
                    latency,
                    success
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            return new Sample(
                    requestId, -1,
                    (System.nanoTime() - start) / 1_000_000.0,
                    false
            );

        } catch (Exception e) {

            return new Sample(
                    requestId, -1,
                    (System.nanoTime() - start) / 1_000_000.0,
                    false
            );
        }
    }

    private static BatchResult runBatch(
            HttpClient client,
            int concurrency,
            int requests
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(concurrency);

        CountDownLatch ready =
                new CountDownLatch(concurrency);

        CountDownLatch start =
                new CountDownLatch(1);

        List<Future<List<Sample>>> futures =
                new ArrayList<>();

        try {

            for (int i = 0; i < concurrency; i++) {

                final int worker = i;

                futures.add(executor.submit(() -> {

                    List<Sample> local = new ArrayList<>();

                    ready.countDown();
                    start.await();

                    for (int requestId = worker + 1;
                         requestId <= requests;
                         requestId += concurrency) {

                        local.add(
                                sendRequest(client, requestId)
                        );
                    }

                    return local;
                }));
            }

            if (!ready.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException(
                        "Workers failed to initialize."
                );
            }

            long batchStart = System.nanoTime();

            start.countDown();

            List<Sample> allSamples = new ArrayList<>();

            for (Future<List<Sample>> future : futures) {
                allSamples.addAll(future.get());
            }

            double duration =
                    (System.nanoTime() - batchStart)
                            / 1_000_000_000.0;

            allSamples.sort(
                    Comparator.comparingInt(Sample::requestId)
            );

            if (allSamples.size() != requests) {
                throw new IllegalStateException(
                        "Unexpected request count."
                );
            }

            return new BatchResult(allSamples, duration);

        } finally {

            start.countDown();
            executor.shutdownNow();
        }
    }

    private static double percentile(
            List<Double> sorted, double p
    ) {

        if (sorted.isEmpty()) {
            return Double.NaN;
        }

        int index =
                (int) Math.ceil(p * sorted.size()) - 1;

        return sorted.get(Math.max(0, index));
    }

    private static void report(
            int concurrency,
            BatchResult result,
            BufferedWriter writer
    ) throws Exception {

        int total = result.samples().size();

        long successful = result.samples()
                .stream()
                .filter(Sample::success)
                .count();

        long failed = total - successful;

        double duration = result.durationSeconds();

        double throughput = total / duration;

        double successfulThroughput =
                successful / duration;

        double successRate =
                successful * 100.0 / total;

        // Latency statistics use successful requests only.
        List<Double> latencies = result.samples()
                .stream()
                .filter(Sample::success)
                .map(Sample::latencyMs)
                .sorted()
                .toList();

        double mean = latencies.stream()
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(Double.NaN);

        double min = latencies.stream()
                .mapToDouble(Double::doubleValue)
                .min()
                .orElse(Double.NaN);

        double max = latencies.stream()
                .mapToDouble(Double::doubleValue)
                .max()
                .orElse(Double.NaN);

        double variance = latencies.stream()
                .mapToDouble(v -> Math.pow(v - mean, 2))
                .average()
                .orElse(Double.NaN);

        double stddev = Math.sqrt(variance);

        double p50 = percentile(latencies, 0.50);
        double p95 = percentile(latencies, 0.95);
        double p99 = percentile(latencies, 0.99);

        System.out.printf(
                Locale.ROOT,
                """

                RESULTS
                ------------------------------
                Concurrent clients : %d
                Total requests     : %d
                Successful         : %d
                Failed             : %d
                Duration           : %.3f s
                Throughput         : %.2f req/s
                Success throughput : %.2f req/s
                Success rate       : %.2f%%
                Mean latency       : %.3f ms
                Minimum latency    : %.3f ms
                Maximum latency    : %.3f ms
                Std Dev            : %.3f ms
                P50 latency        : %.3f ms
                P95 latency        : %.3f ms
                P99 latency        : %.3f ms
                """,
                concurrency, total, successful, failed,
                duration, throughput, successfulThroughput,
                successRate, mean, min, max, stddev,
                p50, p95, p99
        );

        writer.write(String.format(
                Locale.ROOT,
                "%d,%d,%d,%d,%.6f,%.6f,%.6f,%.6f,"
                        + "%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f%n",
                concurrency, total, successful, failed,
                duration, throughput, successfulThroughput,
                successRate, mean, min, max, stddev,
                p50, p95, p99
        ));
    }
}
