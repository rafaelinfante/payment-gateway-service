# Payment Gateway Service

[![CI](https://github.com/rafaelinfante/payment-gateway-service/actions/workflows/ci.yml/badge.svg)](https://github.com/rafaelinfante/payment-gateway-service/actions/workflows/ci.yml)
[![CodeQL](https://github.com/rafaelinfante/payment-gateway-service/actions/workflows/codeql.yml/badge.svg)](https://github.com/rafaelinfante/payment-gateway-service/actions/workflows/codeql.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F?logo=springboot&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-8-4479A1?logo=mysql&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?logo=docker&logoColor=white)
![Testcontainers](https://img.shields.io/badge/Testcontainers-tested-291A38)

A Spring Boot service that puts one clean REST API in front of several payment gateways.
Create a payment, capture it, refund it, check its status — the caller never needs to know
whether the money is moving through Stripe, Adyen, PayPal or a legacy gateway behind the
scenes. I built it to mirror the multi-gateway work I do day to day, and to have a public,
self-contained reference for the patterns that matter in payments: a clean gateway
abstraction, idempotency, signed webhooks, resilience, and reconciliation.

It runs with **no configuration and no API keys** — a built-in mock gateway is the default,
so `docker compose up` gives you a working payments API in under a minute. Add real sandbox
keys via environment variables and the Stripe, Adyen and PayPal adapters light up.

## Architecture

```mermaid
flowchart LR
    client["REST client"] -->|/api/v1/payments| ctl["Payment controller"]
    hook["Gateway webhook"] -->|"/api/v1/webhooks/{gateway}"| wctl["Webhook controller<br/>(verify + dedup)"]
    ctl --> svc["PaymentService<br/>(state machine)"]
    wctl --> svc
    svc --> store["PaymentStore (short txns)"]
    store --> db[("MySQL + Flyway")]
    svc -->|outside any txn| exec["Resilient executor<br/>(retry + circuit breaker / gateway)"]
    exec --> reg["Adapter registry"]
    reg --> stripe["Stripe"]
    reg --> adyen["Adyen"]
    reg --> paypal["PayPal"]
    reg --> mock["mock-legacy"]
    recon["@Scheduled reconciliation<br/>(virtual threads)"] --> exec
    recon --> store
    svc --> obs["Actuator + Prometheus + correlation id"]
```

A request becomes a `PENDING` payment, the gateway call happens **outside** any database
transaction (wrapped in retry and a per-gateway circuit breaker), and the result is written
back in a second short transaction. Webhooks and a scheduled reconciliation job move the
payment through the rest of its lifecycle.

## Payment lifecycle

Every status change — whether it comes from an API call, a webhook or the reconciliation job —
is checked against this state machine, so a late or duplicated event can never push a payment
into an impossible state.

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> AUTHORIZED: gateway approves (HOSTED webhook / sync)
    PENDING --> FAILED: declined / error
    PENDING --> CANCELLED: cancelled
    AUTHORIZED --> CAPTURED: capture
    AUTHORIZED --> CANCELLED: void
    CAPTURED --> PARTIALLY_REFUNDED: partial refund
    CAPTURED --> REFUNDED: full refund
    PARTIALLY_REFUNDED --> REFUNDED: remaining refunded
    FAILED --> [*]
    CANCELLED --> [*]
    REFUNDED --> [*]
```

## How a payment flows

Creating a payment via the `HOSTED` flow (the `TOKEN` and `CARD` flows are the same up to the
gateway call, but charge synchronously and skip the redirect + webhook). Note the gateway call
sits between two short transactions, never inside one:

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant API as PaymentController
    participant Svc as PaymentService
    participant Store as PaymentStore (tx)
    participant CB as GatewayCallExecutor
    participant GW as Gateway
    participant WH as WebhookController
    participant DB as MySQL

    Client->>API: POST /api/v1/payments + Idempotency-Key
    API->>Svc: createPayment(spec, key)
    Svc->>Store: openPending(spec, key, fingerprint)
    Store->>DB: INSERT payment (PENDING, unique key)
    Svc->>CB: execute(startCheckout)
    Note over CB,GW: retry + per-gateway circuit breaker,<br/>no DB transaction held
    CB->>GW: startCheckout(command)
    GW-->>Svc: hosted checkout URL + reference
    Svc->>Store: attachCheckout(reference, url)
    API-->>Client: 201 PENDING + redirectUrl

    Note over Client,GW: customer enters card on the gateway's hosted page (no card data reaches us)

    GW->>WH: signed webhook (payment authorized/captured)
    WH->>Store: verify signature, dedup, applyExternalOutcome
    Store->>DB: UPDATE status + INSERT event
```

Receiving a webhook. The signature is verified over the raw body, the event is deduplicated,
then applied through the same state machine:

```mermaid
sequenceDiagram
    autonumber
    participant GW as Gateway
    participant WH as WebhookController
    participant V as WebhookVerifier
    participant WS as WebhookService
    participant DB as MySQL

    GW->>WH: POST /api/v1/webhooks/{gateway} (raw body + signature)
    WH->>WS: handle(body, headers)
    WS->>V: verify (constant-time HMAC + replay window)
    alt invalid signature
        V-->>WS: reject
        WH-->>GW: 400 application/problem+json
    else verified
        V-->>WS: notification
        WS->>DB: dedup on (gateway, event id)
        WS->>DB: applyExternalOutcome (state-machine guarded)
        WH-->>GW: 200 processed or duplicate
    end
```

<sub>Diagrams above render inline as Mermaid. Their sources live in [`docs/diagrams`](docs/diagrams) — Graphviz (`.dot`) for the architecture and lifecycle, Mermaid (`.mmd`) for the sequence flows.</sub>

## Card data & PCI scope

A payment can be completed three ways, and the service supports all three so the trade‑off is
explicit — each lands the merchant in a different PCI scope. Pick one per request with `flow`
(default `HOSTED`):

| `flow` | How the card is collected | PCI scope | Lifecycle |
|--------|---------------------------|-----------|-----------|
| `HOSTED` | on the gateway's hosted page (we return a redirect URL) | **SAQ A** — smallest | `PENDING` → confirmed by webhook |
| `TOKEN` | tokenized elsewhere; we charge the token | **SAQ A‑EP** | synchronous result |
| `CARD` | raw card posted to our API | **SAQ D** — full PCI DSS | synchronous result |

`HOSTED` is the recommended default — the card never touches the service. `CARD` is supported to
show the model, but using it in production means SAQ D; treat it as test/sandbox here.

Per‑gateway support (verified against each SDK):

| Gateway | HOSTED | TOKEN | CARD |
|---------|--------|-------|------|
| Stripe | Checkout Session | PaymentIntent + token (`pm_card_visa`) | raw PaymentMethod — **test mode only**; live needs PCI attestation |
| Adyen | Pay by Link | stored payment method | raw card (`/payments`) — live needs PCI DSS |
| PayPal | Orders approval link | vaulted card token | `payment_source.card` — live needs PCI + feature enablement |
| mock‑legacy | local `/mock-checkout` page | any token | raw card (declines `…0002`) |

**HOSTED is webhook‑confirmed:** create returns a `redirectUrl` (PENDING); the customer pays on
the gateway's page; the gateway sends a **signed webhook** which, once verified, moves the payment
to AUTHORIZED/CAPTURED. The webhook — not the browser redirect — is the source of truth.
`TOKEN`/`CARD` are charged server‑side and return the outcome immediately.

> **Real‑gateway webhooks need setup.** A gateway only calls a webhook URL you've **registered in
> its dashboard**, and that URL must be publicly reachable — so for local testing you deploy or run
> a tunnel (`cloudflared tunnel --url http://localhost:8080`, no account; or `ngrok` with your free
> `NGROK_AUTHTOKEN`) and register the resulting URL in the Stripe/Adyen/PayPal portal. The **mock
> needs none of this** — it delivers its webhook to our own endpoint in‑process, so the whole
> hosted → webhook lifecycle runs with zero credentials and zero tunnels.

## Features

- **One API over four gateways** behind a `PaymentGateway` adapter, with gateway-agnostic
  command/result value objects. Stripe, Adyen and PayPal each have genuinely different API
  styles, so the abstraction earns its keep.
- **Three payment flows, with their PCI trade-offs** — `HOSTED` (gateway-hosted page, SAQ A,
  webhook-confirmed), `TOKEN` (charge a token, SAQ A-EP), and `CARD` (raw card, SAQ D). One `flow`
  field per request; see [Card data & PCI scope](#card-data--pci-scope).
- **Idempotent creates** — an `Idempotency-Key` header makes a retried "create payment" safe;
  the same key is also forwarded to the gateway's native idempotency mechanism.
- **Persisted state machine** — `PENDING → AUTHORIZED → CAPTURED → REFUNDED/…` with an
  append-only event log. Illegal or out-of-order transitions are rejected, including ones
  arriving from webhooks.
- **Signed webhooks** with constant-time signature comparison, timestamp/replay protection,
  and deduplication so a redelivered event is a no-op.
- **Resilience4j** retry and circuit breaker on every outbound call, isolated per gateway.
- **Reconciliation job** that checks in-flight payments against the gateway and corrects drift,
  fanning out status calls on **virtual threads** (Java 21).
- **Observability** — actuator health/info plus a Prometheus endpoint (JVM, HTTP and the
  per-gateway Resilience4j metrics), a request correlation id on every log line, and structured
  JSON logging you can switch on for a log pipeline.
- **Flyway** migrations, **OpenAPI/Swagger** docs and RFC 9457 problem responses.

## Tech stack

Java 21 · Spring Boot 3.5 (Web, Data JPA, Validation, Actuator) · MySQL 8 + Flyway ·
Resilience4j · MapStruct · springdoc-openapi · Stripe / Adyen / PayPal official SDKs ·
JUnit 5 + Mockito + Testcontainers · Docker / Docker Compose · GitHub Actions.

## Run it in 30 seconds

```bash
docker compose up --build
```

That starts MySQL and the service on `http://localhost:8080`.

**Open [`http://localhost:8080`](http://localhost:8080) for the built-in live console.** It drives the
same REST API as `curl`/Swagger, so you can follow a payment through its whole lifecycle in the browser:

1. **Create** a payment (defaults to the `HOSTED` flow on the mock gateway — no keys).
2. Click **Complete checkout**. A short notice explains that the card is entered on the gateway's own
   **hosted page** (PCI SAQ A) — in production a full-page **redirect** to Stripe / Adyen / PayPal, never
   an iframe — then opens that page in a **new tab**. (You can also *simulate* Pay / Decline in place.)
3. A **signed webhook** confirms the payment and it flips to `CAPTURED`; then **capture** an authorized
   payment or **refund** it (partially or in full). Tap any payment to expand its **event timeline**,
   which distinguishes `API` from `WEBHOOK` transitions.

The list and event logs refresh live. It's a single dependency-free page (no build step, no framework)
and works on desktop and mobile.

![Live console: create a payment and watch it move through PENDING, CAPTURED and PARTIALLY_REFUNDED, with a per-payment event timeline showing the API and signed-webhook transitions](docs/diagrams/console.gif)

Prefer the API? Create a payment — you get back a PENDING payment and a hosted-checkout URL (no card
data is taken by this service):

```bash
curl -s -X POST http://localhost:8080/api/v1/payments \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-001' \
  -d '{"amount": 4990, "currency": "EUR", "description": "Annual plan"}'
```

```json
{
  "id": "0b35fbdc-ef19-4591-8a70-1b3e4c670f97",
  "gateway": "mock-legacy",
  "gatewayReference": "LGY-918a4669bead4836",
  "amount": 4990,
  "currency": "EUR",
  "status": "PENDING",
  "captureMethod": "AUTOMATIC",
  "redirectUrl": "http://localhost:8080/mock-checkout/LGY-918a4669bead4836"
}
```

Open `redirectUrl` in a browser and click **Pay** — the mock gateway's stand-in for a
gateway-hosted card page. It posts a signed webhook back and the payment flips to **CAPTURED**,
exactly as a real gateway would (see [Card data & PCI scope](#card-data--pci-scope)). The same
thing from the terminal:

```bash
# the mock "hosted page" signs and delivers a webhook, just like Stripe/Adyen/PayPal would
curl -s -X POST "http://localhost:8080/mock-checkout/LGY-918a4669bead4836/complete?outcome=pay"
```

Amounts are always in the currency's **minor units** (cents), so `4990` is €49.90.

Swagger UI: `http://localhost:8080/swagger-ui.html` · OpenAPI JSON: `/v3/api-docs`.

**Inspecting the database.** The MySQL container is published on host port **3307** (so it does
not clash with a MySQL already on `3306`). Point any SQL client — DBeaver, `mysql`, etc. — at
`127.0.0.1:3307` with database, username and password all `payments` to browse the `payments`,
`payment_events` and `webhook_events` tables. The data lives in the `mysql-data` Docker volume,
not your host MySQL.

## API overview

| Method | Path | Description |
|--------|------|-------------|
| `POST` | `/api/v1/payments` | Create a payment (`Idempotency-Key` header optional) |
| `POST` | `/api/v1/payments/{id}/capture` | Capture an authorized payment (full or partial) |
| `POST` | `/api/v1/payments/{id}/refund` | Refund a captured payment (full or partial) |
| `GET`  | `/api/v1/payments/{id}` | Fetch a payment |
| `GET`  | `/api/v1/payments` | List payments (paged) |
| `GET`  | `/api/v1/payments/{id}/events` | The payment's audit trail |
| `POST` | `/api/v1/webhooks/{gateway}` | Receive a signed gateway webhook |

Explore it in **Swagger UI** at `/swagger-ui.html`. The generated spec is committed at
[`docs/openapi.yaml`](docs/openapi.yaml), and [`requests.http`](requests.http) has ready-to-run
calls for the IntelliJ / VS Code HTTP client.

![Swagger UI listing the payments and webhooks endpoints](docs/diagrams/swagger-ui.png)

Choosing a flow (see [Card data & PCI scope](#card-data--pci-scope)):

```bash
# HOSTED (default): returns a redirectUrl; PENDING until the webhook confirms
curl -s -X POST http://localhost:8080/api/v1/payments -H 'Content-Type: application/json' \
  -d '{"amount": 4990, "currency": "EUR"}'

# TOKEN: charge a payment-method token; synchronous
curl -s -X POST http://localhost:8080/api/v1/payments -H 'Content-Type: application/json' \
  -d '{"amount": 4990, "currency": "EUR", "flow": "TOKEN", "paymentMethodToken": "pm_card_visa"}'

# CARD: raw card to our API (SAQ D; test cards only); synchronous
curl -s -X POST http://localhost:8080/api/v1/payments -H 'Content-Type: application/json' \
  -d '{"amount": 4990, "currency": "EUR", "flow": "CARD",
       "card": {"number": "4242424242424242", "expiryMonth": "12", "expiryYear": "2030", "cvc": "123"}}'
```

Authorize now and capture later (two-step):

```bash
# Authorize only
ID=$(curl -s -X POST http://localhost:8080/api/v1/payments \
  -H 'Content-Type: application/json' \
  -d '{"amount": 2000, "currency": "EUR", "captureMethod": "MANUAL"}' | jq -r .id)

# Capture the full amount
curl -s -X POST http://localhost:8080/api/v1/payments/$ID/capture

# Partial refund of 5.00
curl -s -X POST http://localhost:8080/api/v1/payments/$ID/refund \
  -H 'Content-Type: application/json' -d '{"amount": 500}'
```

## Design decisions

**Why an adapter layer.** The three real gateways open a hosted checkout in three different
ways — Stripe via a Checkout Session, Adyen via Pay by Link, PayPal via an Orders v2
buyer-approval link — and use different amount formats (minor units vs decimal strings) and
status models (Adyen has no synchronous status call, so that adapter opts out of reconciliation).
Each adapter translates its provider onto the same operations (`startCheckout`, capture, refund,
status), so the service, the controllers and the tests are written once.

**How idempotency works.** A client sends an `Idempotency-Key`. The key is stored on the
payment under a unique constraint, alongside a SHA-256 fingerprint of the request. Replaying
the identical request returns the original payment; reusing the key with a different body is a
`409`. A concurrent double-submit is caught by the unique constraint, not a race. The same key
is forwarded to the gateway so even the outbound call is de-duplicated.

**Transactions stay off the network.** Persistence lives in `PaymentStore` in short
transactions; the gateway call happens between them with nothing locked. Holding a row lock
open across a slow third-party call is one of the classic ways a payments service falls over
under load, so I kept the boundary explicit.

**Webhook verification.** Signatures are checked over the **raw** request body (the bytes the
provider signed), compared in constant time with `MessageDigest.isEqual`, and bound to a
timestamp to reject replays. Events are deduplicated on `(gateway, event_id)` so redelivery
can never double-apply. Each gateway's real scheme is implemented: the mock uses a Stripe-style
`t=…,v1=…` HMAC, Stripe delegates to the SDK's `Webhook.constructEvent`, Adyen validates the
notification HMAC, and PayPal verifies the transmission signature against its certificate
(with the cert host checked first, so the cert URL can't be used for SSRF).

**Resilience per gateway.** Outbound calls run through Resilience4j retry + circuit breaker,
created from the registries keyed by gateway id. A flapping Stripe endpoint trips only Stripe's
breaker; Adyen and PayPal keep working. Only transient failures (timeouts, 5xx) are retried —
a declined card is a normal result, not an exception.

**Virtual threads.** Reconciliation is almost entirely network wait, so it fans out status
checks on a virtual-thread-per-task executor; Tomcat also serves requests on virtual threads
(`spring.threads.virtual.enabled`). Java 21 is the one place in my stack I get to use them, and
an I/O-bound payments service is a clean fit.

**Why Spring Boot 3.5 and not 4.x.** Boot 4 is out, but for a service whose whole point is
reliability I wanted the version the resilience and observability ecosystem is fully settled on.
3.5 also matches the stack I run in production, so the choices here are ones I can stand behind.

## Observability

- `GET /actuator/health` (with liveness/readiness probes), `GET /actuator/info` (build version),
  and `GET /actuator/prometheus` for metrics. JVM, HTTP server timings and the per-gateway
  Resilience4j circuit-breaker/retry instances are all scraped from there.
- Every request gets a correlation id — an inbound `X-Request-Id` is honoured, otherwise one is
  generated — echoed on the response and attached to every log line, so a request's logs tie
  together:
  ```
  ... [trace-XYZ] n.r.payments.service.PaymentService : payment 3e3aac55-… CAPTURED on gateway mock-legacy for 4990 EUR
  ```
- Logs are human-readable by default. Set `LOG_FORMAT=ecs` (or `gelf`, `logstash`) for structured
  JSON via Spring Boot's native structured logging — the same line becomes:
  ```json
  {"@timestamp":"…","log":{"level":"INFO"},"message":"payment 8243… CAPTURED on gateway mock-legacy for 100 EUR","requestId":"trace-JSON-7","ecs":{"version":"8.11"}}
  ```

## Testing

```bash
./mvnw verify
```

Unit tests cover the state machine, money arithmetic, idempotency, flow validation, the
constant-time webhook verifiers (including tampered-signature and replay cases, plus the Adyen
HMAC and PayPal RSA verifiers), and the mock adapter's three flows. An integration test spins up
**MySQL with Testcontainers** and drives the real HTTP API end to end across all three flows —
HOSTED (complete on the mock page so the webhook captures it), TOKEN and CARD (synchronous,
including a decline) — plus manual capture, partial refund, and rejection of a forged webhook,
against Flyway-migrated schema with JPA validation enabled. The same `mvn verify` runs in GitHub
Actions on every push.

### Quality & security

CI runs more than the build: **JaCoCo** produces a coverage report on every run, **CodeQL** scans
the code for vulnerabilities, and **Dependabot** keeps dependencies and Actions current. It mirrors
the SonarQube/quality-gate and security-monitoring workflow I run in production; a SonarCloud gate
slots in with a token when wanted.

## Configuration

Nothing is required to run. To enable a real sandbox gateway, set its environment variables
(see [`.env.example`](.env.example)) and it registers itself automatically:

| Gateway | Variables |
|---------|-----------|
| Stripe | `STRIPE_API_KEY`, `STRIPE_WEBHOOK_SECRET` |
| Adyen | `ADYEN_API_KEY`, `ADYEN_MERCHANT_ACCOUNT`, `ADYEN_HMAC_KEY` |
| PayPal | `PAYPAL_CLIENT_ID`, `PAYPAL_CLIENT_SECRET`, `PAYPAL_WEBHOOK_ID` |

Choose the gateway per request with `"gateway": "stripe"`, or set `PAYMENTS_DEFAULT_GATEWAY`.

> **Where the keys go.** Copy `.env.example` to `.env` and put your sandbox keys there — `.env`
> is gitignored, so they never reach GitHub. CI needs no keys: its tests run on the mock gateway
> and Testcontainers. If you later want CI or a deployment to call the real gateways, store the
> keys as GitHub Actions **repository secrets** (Settings → Secrets and variables → Actions),
> never in the repo.

### Sandbox test instruments

Published, non-secret test values for each flow:

| Gateway | HOSTED / CARD test card | TOKEN test token |
|---------|-------------------------|------------------|
| Stripe | `4242 4242 4242 4242`, any future expiry, any CVC | `pm_card_visa` |
| Adyen | `4111 1111 1111 1111`, expiry `03/2030`, CVC `737` | a vaulted stored-payment-method id |
| PayPal | a sandbox buyer account from the dashboard | a vaulted card token |

For `HOSTED` the card is entered on the gateway's page; for `CARD` it's posted to the API (test
mode). Against the **mock** gateway, the `CARD` flow declines numbers ending `0002`, and for
`HOSTED` you open the returned `redirectUrl` and click **Pay**/**Decline**
(or `POST /mock-checkout/{ref}/complete?outcome=pay|decline`).

## Roadmap

- A small reconciliation dashboard endpoint exposing mismatch counts as metrics.
- Per-gateway routing rules (currency, amount, success-rate-based failover).
- A hosted demo so the Swagger UI can be tried without cloning.
