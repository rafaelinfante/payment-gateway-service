package net.rafaelinfante.payments;

import static io.restassured.RestAssured.given;
import static io.restassured.http.ContentType.JSON;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;

import io.restassured.RestAssured;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@TestPropertySource(properties = {
        "payments.reconciliation.enabled=false",
        "payments.mock-legacy.webhook-secret=whsec_integration_test"
})
class PaymentApiIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @LocalServerPort
    int port;

    @BeforeEach
    void setUp() {
        RestAssured.baseURI = "http://localhost";
        RestAssured.port = port;
    }

    @Test
    void createOpensAHostedCheckoutAndStaysPending() {
        // mirrors the README example: no "gateway" field, relies on the default
        given().contentType(JSON)
                .header("Idempotency-Key", "demo-" + UUID.randomUUID())
                .body(Map.of("amount", 4990, "currency", "EUR", "description", "Annual plan"))
                .when().post("/api/v1/payments")
                .then().statusCode(201)
                .header("Location", notNullValue())
                .body("gateway", equalTo("mock-legacy"))
                .body("status", equalTo("PENDING"))
                .body("gatewayReference", startsWith("LGY-"))
                .body("redirectUrl", containsString("/mock-checkout/"));
    }

    @Test
    void capturesViaTheHostedPageWebhook() {
        String reference = given().contentType(JSON)
                .body(Map.of("amount", 4990, "currency", "EUR"))
                .when().post("/api/v1/payments")
                .then().statusCode(201).body("status", equalTo("PENDING"))
                .extract().path("gatewayReference");
        String id = lookupIdByReference(reference);

        payOnHostedPage(reference);

        given().when().get("/api/v1/payments/{id}", id)
                .then().statusCode(200)
                .body("status", equalTo("CAPTURED"))
                .body("capturedAmount", equalTo(4990));
    }

    @Test
    void replaysCreateWithTheSameIdempotencyKey() {
        Map<String, Object> body = Map.of("amount", 1500, "currency", "USD");
        String key = "idem-" + UUID.randomUUID();

        String first = given().contentType(JSON).header("Idempotency-Key", key).body(body)
                .when().post("/api/v1/payments").then().statusCode(201).extract().path("id");
        String second = given().contentType(JSON).header("Idempotency-Key", key).body(body)
                .when().post("/api/v1/payments").then().statusCode(201).extract().path("id");

        org.assertj.core.api.Assertions.assertThat(second).isEqualTo(first);
    }

    @Test
    void manualCaptureThenPartialRefund() {
        String reference = given().contentType(JSON)
                .body(Map.of("amount", 2000, "currency", "EUR", "captureMethod", "MANUAL"))
                .when().post("/api/v1/payments")
                .then().statusCode(201).body("status", equalTo("PENDING"))
                .extract().path("gatewayReference");
        String id = lookupIdByReference(reference);

        // customer authorizes on the hosted page -> AUTHORIZED via webhook
        payOnHostedPage(reference);
        given().when().get("/api/v1/payments/{id}", id)
                .then().statusCode(200).body("status", equalTo("AUTHORIZED"));

        given().contentType(JSON).when().post("/api/v1/payments/{id}/capture", id)
                .then().statusCode(200).body("status", equalTo("CAPTURED")).body("capturedAmount", equalTo(2000));

        given().contentType(JSON).body(Map.of("amount", 500))
                .when().post("/api/v1/payments/{id}/refund", id)
                .then().statusCode(200)
                .body("status", equalTo("PARTIALLY_REFUNDED"))
                .body("refundedAmount", equalTo(500));
    }

    @Test
    void recordsADeclineFromTheHostedPageAsFailed() {
        String reference = given().contentType(JSON)
                .body(Map.of("amount", 1000, "currency", "EUR"))
                .when().post("/api/v1/payments")
                .then().statusCode(201).extract().path("gatewayReference");
        String id = lookupIdByReference(reference);

        given().queryParam("outcome", "decline")
                .when().post("/mock-checkout/{reference}/complete", reference)
                .then().statusCode(200);

        given().when().get("/api/v1/payments/{id}", id)
                .then().statusCode(200).body("status", equalTo("FAILED"));
    }

    @Test
    void exposesThePaymentAuditTrail() {
        String reference = given().contentType(JSON)
                .body(Map.of("amount", 1200, "currency", "EUR"))
                .when().post("/api/v1/payments").then().statusCode(201).extract().path("gatewayReference");
        String id = lookupIdByReference(reference);
        payOnHostedPage(reference);

        given().when().get("/api/v1/payments/{id}/events", id)
                .then().statusCode(200)
                .body("size()", greaterThanOrEqualTo(2))
                .body("toStatus", hasItem("CAPTURED"));
    }

    @Test
    void returnsProblemDetailForUnknownPayment() {
        given().when().get("/api/v1/payments/{id}", UUID.randomUUID())
                .then().statusCode(404)
                .contentType("application/problem+json")
                .body("code", equalTo("payment_not_found"));
    }

    @Test
    void rejectsInvalidCreateRequest() {
        given().contentType(JSON)
                .body(Map.of("amount", 0, "currency", "EU"))
                .when().post("/api/v1/payments")
                .then().statusCode(400)
                .body("code", equalTo("validation_failed"));
    }

    @Test
    void rejectsAWebhookWithAnInvalidSignature() {
        String payload = """
                {"id":"evt-bad","type":"payment.captured","reference":"LGY-unknown","status":"CAPTURED"}""";
        long ts = java.time.Instant.now().getEpochSecond();
        String forged = "t=%d,v1=%s".formatted(ts, "deadbeef");

        given().contentType(JSON).header("X-Webhook-Signature", forged).body(payload)
                .when().post("/api/v1/webhooks/mock-legacy")
                .then().statusCode(400).body("code", equalTo("webhook_verification_failed"));
    }

    @Test
    void tokenFlowChargesSynchronously() {
        given().contentType(JSON)
                .body(Map.of("amount", 3000, "currency", "EUR", "flow", "TOKEN", "paymentMethodToken", "tok_visa"))
                .when().post("/api/v1/payments")
                .then().statusCode(201)
                .body("status", equalTo("CAPTURED"))
                .body("capturedAmount", equalTo(3000))
                .body("redirectUrl", nullValue());
    }

    @Test
    void cardFlowChargesSynchronously() {
        given().contentType(JSON)
                .body(Map.of("amount", 2500, "currency", "EUR", "flow", "CARD",
                        "card", Map.of("number", "4242424242424242", "expiryMonth", "12",
                                "expiryYear", "2030", "cvc", "123", "holderName", "Jane Doe")))
                .when().post("/api/v1/payments")
                .then().statusCode(201).body("status", equalTo("CAPTURED")).body("capturedAmount", equalTo(2500));
    }

    @Test
    void cardFlowDeclineIsRecordedAsFailed() {
        given().contentType(JSON)
                .body(Map.of("amount", 1000, "currency", "EUR", "flow", "CARD",
                        "card", Map.of("number", "4000000000000002", "expiryMonth", "12",
                                "expiryYear", "2030", "cvc", "123", "holderName", "Jane Doe")))
                .when().post("/api/v1/payments")
                .then().statusCode(201).body("status", equalTo("FAILED"));
    }

    /** Drives the mock hosted-checkout page's "Pay" button, which signs and delivers a webhook. */
    private static void payOnHostedPage(String reference) {
        given().queryParam("outcome", "pay")
                .when().post("/mock-checkout/{reference}/complete", reference)
                .then().statusCode(200);
    }

    private static String lookupIdByReference(String reference) {
        return given().queryParam("size", 100)
                .when().get("/api/v1/payments")
                .then().statusCode(200)
                .extract().path("content.find { it.gatewayReference == '%s' }.id".formatted(reference));
    }
}
