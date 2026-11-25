package com.paymesh.account;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:5433/paymesh_test",
        "server.address=127.0.0.1"
    }
)
class AccountApiIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @BeforeEach
    void verifyTestDatabase() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertEquals(
                "paymesh_test",
                database,
                "Tests must never modify the development database"
        );
    }

    // -------------------------------------------------
    // HELPER METHODS
    // -------------------------------------------------

    private String uniqueVpa() {

        return "it" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 12)
                + "@paymesh";
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + port + "/api/accounts";
    }

    private String accountJson(String vpa) {

        return """
                {
                    "vpa": "%s",
                    "holderName": "Integration Test"
                }
                """.formatted(vpa);
    }

    private HttpRequest postRequest(String json) {

        return HttpRequest.newBuilder()
                .uri(URI.create(baseUrl()))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
    }

    private HttpResponse<String> post(String json)
            throws Exception {

        return client.send(
                postRequest(json),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> get(String path)
            throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build();

        return client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private void assertStatus(
            int expected,
            HttpResponse<String> response) {

        assertEquals(
                expected,
                response.statusCode(),
                response.body()
        );
    }

    private void assertField(
            String body,
            String field,
            String expectedValue) {

        String expression =
                "\"" + Pattern.quote(field)
                + "\"\\s*:\\s*\""
                + Pattern.quote(expectedValue)
                + "\"";

        assertTrue(
                Pattern.compile(expression)
                        .matcher(body)
                        .find(),
                "Missing expected field: "
                        + field + "=" + expectedValue
                        + "\nResponse: " + body
        );
    }

    private long accountCount(String vpa) {

        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM accounts WHERE vpa = ?",
                Long.class,
                vpa
        );

        return count == null ? 0 : count;
    }

    private void createAccount(String vpa)
            throws Exception {

        assertStatus(201, post(accountJson(vpa)));
    }

    // -------------------------------------------------
    // TEST 01: ACCOUNT CREATION AND DATABASE PERSISTENCE
    // -------------------------------------------------

    @Test
    void shouldCreateAccountWithZeroBalance()
            throws Exception {

        String vpa = uniqueVpa();

        HttpResponse<String> response =
                post(accountJson(vpa));

        assertStatus(201, response);

        assertField(response.body(), "vpa", vpa);
        assertField(response.body(), "currency", "INR");
        assertField(response.body(), "status", "ACTIVE");

        assertEquals(1L, accountCount(vpa));

        BigDecimal balance = jdbcTemplate.queryForObject(
                "SELECT balance FROM accounts WHERE vpa = ?",
                BigDecimal.class,
                vpa
        );

        assertNotNull(balance);
        assertEquals(0, balance.compareTo(BigDecimal.ZERO));

        Long version = jdbcTemplate.queryForObject(
                "SELECT version FROM accounts WHERE vpa = ?",
                Long.class,
                vpa
        );

        assertEquals(0L, version.longValue());
    }

    // -------------------------------------------------
    // TEST 02: RETRIEVE ALL ACCOUNTS
    // -------------------------------------------------

    @Test
    void shouldRetrieveAccountList()
            throws Exception {

        String vpa = uniqueVpa();

        createAccount(vpa);

        HttpResponse<String> response = get("");

        assertStatus(200, response);
        assertField(response.body(), "vpa", vpa);
    }

    // -------------------------------------------------
    // TEST 03: RETRIEVE ACCOUNT BY UUID
    // -------------------------------------------------

    @Test
    void shouldRetrieveAccountByUuid()
            throws Exception {

        String vpa = uniqueVpa();

        createAccount(vpa);

        UUID accountId = jdbcTemplate.queryForObject(
                "SELECT account_id FROM accounts WHERE vpa = ?",
                UUID.class,
                vpa
        );

        assertNotNull(accountId);

        HttpResponse<String> response =
                get("/" + accountId);

        assertStatus(200, response);
        assertField(response.body(), "vpa", vpa);

        assertField(
                response.body(),
                "accountId",
                accountId.toString()
        );
    }

    // -------------------------------------------------
    // TEST 04: CASE-INSENSITIVE VPA LOOKUP
    // -------------------------------------------------

    @Test
    void shouldRetrieveAccountUsingVpa()
            throws Exception {

        String vpa = uniqueVpa();

        createAccount(vpa);

        HttpResponse<String> normalResponse =
                get("/vpa/" + vpa);

        assertStatus(200, normalResponse);
        assertField(normalResponse.body(), "vpa", vpa);

        HttpResponse<String> uppercaseResponse =
                get("/vpa/" + vpa.toUpperCase(Locale.ROOT));

        assertStatus(200, uppercaseResponse);
        assertField(uppercaseResponse.body(), "vpa", vpa);
    }

    // -------------------------------------------------
    // TEST 05: ACCOUNT STATUS FILTERING
    // -------------------------------------------------

    @Test
    void shouldFilterAccountsByStatus()
            throws Exception {

        String activeVpa = uniqueVpa();
        String suspendedVpa = uniqueVpa();

        createAccount(activeVpa);
        createAccount(suspendedVpa);

        // Create a suspended test fixture in the test DB.

        int updated = jdbcTemplate.update(
                """
                UPDATE accounts
                SET status = 'SUSPENDED'
                WHERE vpa = ?
                """,
                suspendedVpa
        );

        assertEquals(1, updated);

        HttpResponse<String> activeResponse =
                get("?status=ACTIVE");

        assertStatus(200, activeResponse);

        assertField(
                activeResponse.body(),
                "vpa",
                activeVpa
        );

        assertFalse(
                activeResponse.body().contains(suspendedVpa)
        );

        HttpResponse<String> suspendedResponse =
                get("?status=SUSPENDED");

        assertStatus(200, suspendedResponse);

        assertField(
                suspendedResponse.body(),
                "vpa",
                suspendedVpa
        );
    }

    // -------------------------------------------------
    // TEST 06: DUPLICATE VPA REJECTION
    // -------------------------------------------------

    @Test
    void shouldRejectDuplicateVpa()
            throws Exception {

        String vpa = uniqueVpa();

        createAccount(vpa);

        HttpResponse<String> response =
                post(accountJson(vpa));

        assertStatus(409, response);

        assertField(
                response.body(),
                "errorCode",
                "DUPLICATE_VPA"
        );

        assertEquals(1L, accountCount(vpa));
    }

    // -------------------------------------------------
    // TEST 07: REQUEST VALIDATION
    // -------------------------------------------------

    @Test
    void shouldRejectInvalidAccountRequest()
            throws Exception {

        HttpResponse<String> response = post("""
                {
                    "vpa": "",
                    "holderName": ""
                }
                """);

        assertStatus(400, response);

        assertField(
                response.body(),
                "errorCode",
                "VALIDATION_ERROR"
        );

        assertEquals(0L, accountCount(""));
    }

    // -------------------------------------------------
    // TEST 08: ACCOUNT NOT FOUND
    // -------------------------------------------------

    @Test
    void shouldReturnNotFoundForUnknownAccount()
            throws Exception {

        HttpResponse<String> vpaResponse =
                get("/vpa/" + uniqueVpa());

        assertStatus(404, vpaResponse);

        assertField(
                vpaResponse.body(),
                "errorCode",
                "ACCOUNT_NOT_FOUND"
        );

        HttpResponse<String> uuidResponse =
                get("/" + UUID.randomUUID());

        assertStatus(404, uuidResponse);

        assertField(
                uuidResponse.body(),
                "errorCode",
                "ACCOUNT_NOT_FOUND"
        );
    }

    // -------------------------------------------------
    // TEST 09: MALFORMED ACCOUNT UUID
    // -------------------------------------------------

    @Test
    void shouldRejectInvalidUuid()
            throws Exception {

        HttpResponse<String> response =
                get("/invalid-uuid");

        assertStatus(400, response);

        assertField(
                response.body(),
                "errorCode",
                "INVALID_PARAMETER"
        );
    }

    // -------------------------------------------------
    // TEST 10: INVALID ACCOUNT STATUS
    // -------------------------------------------------

    @Test
    void shouldRejectInvalidStatus()
            throws Exception {

        HttpResponse<String> response =
                get("?status=INVALID_STATUS");

        assertStatus(400, response);

        assertField(
                response.body(),
                "errorCode",
                "INVALID_PARAMETER"
        );
    }

    // -------------------------------------------------
    // TEST 11: MALFORMED JSON REQUEST
    // -------------------------------------------------

    @Test
    void shouldRejectMalformedJson()
            throws Exception {

        HttpResponse<String> response =
                post("{\"vpa\":");

        assertStatus(400, response);

        assertField(
                response.body(),
                "errorCode",
                "MALFORMED_REQUEST"
        );
    }

    // -------------------------------------------------
    // TEST 12: CONCURRENT DUPLICATE ACCOUNT CREATION
    // -------------------------------------------------

    @Test
    void shouldPreventConcurrentDuplicateAccounts() {

        String vpa = uniqueVpa();

        int concurrentClients = 8;

        List<CompletableFuture<HttpResponse<String>>> requests =
                new ArrayList<>();

        for (int i = 0; i < concurrentClients; i++) {

            requests.add(
                    client.sendAsync(
                            postRequest(accountJson(vpa)),
                            HttpResponse.BodyHandlers.ofString()
                    )
            );
        }

        CompletableFuture.allOf(
                requests.toArray(new CompletableFuture<?>[0])
        ).join();

        int created = 0;
        int conflicts = 0;

        for (CompletableFuture<HttpResponse<String>> future
                : requests) {

            HttpResponse<String> response = future.join();

            if (response.statusCode() == 201) {

                created++;

            } else if (response.statusCode() == 409) {

                conflicts++;

                assertField(
                        response.body(),
                        "errorCode",
                        "DUPLICATE_VPA"
                );

            } else {

                fail(
                        "Unexpected HTTP status: "
                                + response.statusCode()
                                + "\n" + response.body()
                );
            }
        }

        assertEquals(1, created);
        assertEquals(concurrentClients - 1, conflicts);
        assertEquals(1L, accountCount(vpa));
    }
}