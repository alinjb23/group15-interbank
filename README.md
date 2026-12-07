# Group 15 · Interbank Payment Service (Interbank SOAP)

SENG315 Homework II. A Spring Boot service that moves money between two banks:

| Layer | Technology | Where |
|---|---|---|
| API | SOAP (Spring Web Services, contract-first XSD → WSDL) | `api/`, `src/main/resources/xsd/interbank.xsd` |
| Messaging | Apache Kafka (spring-kafka) | `messaging/` |
| Data | Hibernate / JPA on PostgreSQL (H2 locally) | `domain/`, `repository/` |
| UI | Static page served at `/` that calls the SOAP API | `src/main/resources/static/` |

## Architecture

One Spring Boot application with three layers. The browser UI and any SOAP client use the same API. Kafka sits between the API and the part that settles a transfer, so settlement is asynchronous.

```mermaid
flowchart LR
  subgraph Clients["UI and clients"]
    UI["Browser UI (static page)"]
    Client["Postman / SoapUI"]
  end

  subgraph ApiLayer["API layer"]
    API["SOAP endpoint<br/>XSD validation, fault mapping"]
  end

  subgraph ServiceLayer["Service layer"]
    SVC["TransferService, QueryService, AuditService"]
  end

  subgraph MessagingLayer["Messaging layer (Kafka)"]
    PUB["Event publisher<br/>after DB commit"]
    CON1["Receiving-bank consumer<br/>settles the transfer"]
    CON2["Audit consumer<br/>records every event"]
    REP["Republisher<br/>re-sends stuck PENDING transfers"]
    T1{{"Kafka topic<br/>interbank.transfer.initiated"}}
    T2{{"Kafka topic<br/>interbank.transfer.settled"}}
    DLT{{"Dead-letter topics<br/>*.dlt"}}
  end

  subgraph DataLayer["Data layer"]
    DB[("Relational DB<br/>PostgreSQL, H2 locally")]
  end

  UI -->|SOAP over HTTP /ws| API
  Client -->|SOAP over HTTP /ws| API
  API --> SVC
  SVC --> PUB
  CON1 --> SVC
  CON2 --> SVC
  REP --> PUB
  SVC <-->|Hibernate / JPA| DB
  PUB -->|TRANSFER_INITIATED| T1
  T1 --> CON1
  CON1 -->|TRANSFER_SETTLED| T2
  T1 --> CON2
  T2 --> CON2
  T1 -. "after 3 failed retries" .-> DLT

  classDef layer fill:none,stroke:#888,stroke-width:2px,stroke-dasharray:6 4
  class Clients,ApiLayer,ServiceLayer,MessagingLayer,DataLayer layer
```

| Layer | What it does | Main classes |
|---|---|---|
| API | Exposes the seven SOAP operations, validates every request and response against the XSD, and turns exceptions into SOAP faults with a machine-readable code | `WebServiceConfig`, `InterbankEndpoint`, `InterbankFaultResolver`, `SoapMapper` |
| Services | Holds the business rules: initiate, settle, queries, audit. Each runs in its own database transaction | `TransferService`, `QueryService`, `AuditService` |
| Messaging | Publishes an event only after the database commit, consumes it to settle and to audit, retries failures and parks bad messages in dead-letter topics | `TransferEventPublisher`, `SettlementConsumer`, `AuditConsumer`, `PendingTransferRepublisher`, `KafkaConfig` |
| Data | Maps the domain to tables and enforces integrity with a unique IBAN, a unique idempotency key, a non-negative balance check and optimistic locking | `Bank`, `Account`, `Transfer`, `AuditLog` and their repositories |
| UI | A static page that calls `/ws` from the browser. It shows the settlement board, accounts, a verify view and the Kafka event log, and it displays faults | `static/index.html`, `js/app.js`, `js/soap.js` |

Design decisions:
- **Publish after commit.** An event is sent only once the debit and the PENDING transfer are saved, so Kafka never announces a transfer the database does not hold.
- **At-least-once delivery.** The consumers can see a message twice, so settlement and auditing are idempotent: settling an already settled transfer does nothing, and the audit table has a unique topic, partition and offset.
- **Recovery.** A scheduled job re-publishes transfers that stay PENDING, so a crash between commit and publish does not lose a transfer.
- **Profiles.** `cloud` switches to PostgreSQL, and `kafka-mtls` or `kafka-sasl` connects to a hosted Kafka. Locally the app runs with an embedded Kafka broker and in-memory H2, so no Docker is needed.

## How a transfer works

1. `InitiateTransfer` checks the request against the XSD, then checks business rules: the account exists, is active, has the funds and the right currency, and the destination bank exists. It debits the sender and saves the transfer as **PENDING** in one transaction.
2. After that transaction commits, a `TRANSFER_INITIATED` event goes to `interbank.transfer.initiated`.
3. The receiving-bank consumer credits the destination and marks the transfer **COMPLETED**. If the destination account is unknown, frozen, or in another currency, it refunds the sender and marks the transfer **REJECTED**. It then publishes `TRANSFER_SETTLED`.
4. An audit consumer writes every event (topic, partition, offset) to the `audit_log` table. `VerifyTransaction` returns *verified* only when the transfer is COMPLETED and both events are recorded.

Safety nets:
- **Idempotency keys:** a replay returns the original transfer; the same key with a different payload is a fault.
- **Optimistic locking** on accounts.
- **DB check constraint:** balance ≥ 0.
- **Dead-letter topics:** `<topic>.dlt`, after 3 retries.
- **Republisher:** a scheduled job re-sends PENDING transfers that are stuck.

## SOAP operations

WSDL: `http://localhost:8080/ws/interbank.wsdl` · endpoint: `POST /ws` · namespace: `http://group15.com/interbank`

| Operation | Purpose |
|---|---|
| `InitiateTransfer` | Start a transfer (idempotencyKey, fromIban, toIban, toBankCode, amount, currency, description?) |
| `VerifyTransaction` | Status of a transfer plus its Kafka event trail |
| `GetAccount` | Balance inquiry by IBAN |
| `ListBanks`, `ListAccounts` | Reference data |
| `ListTransactions` | Filter by IBAN and/or status, with a limit of 1–100 |
| `GetAuditLog` | Latest Kafka events consumed |

Errors come back as SOAP faults with a machine-readable `<code>` in the detail. Examples: `INSUFFICIENT_FUNDS`, `ACCOUNT_NOT_FOUND`, `CURRENCY_MISMATCH`, `SAME_ACCOUNT`, `ACCOUNT_FROZEN`, `IDEMPOTENCY_CONFLICT`, `TRANSACTION_NOT_FOUND`. Schema violations come back as Client faults with a `ValidationError` detail.

Sample request:

```xml
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:ib="http://group15.com/interbank">
  <soapenv:Body>
    <ib:InitiateTransferRequest>
      <ib:idempotencyKey>demo-0001</ib:idempotencyKey>
      <ib:fromIban>TR150001000000000000000001</ib:fromIban>
      <ib:toIban>TR150002000000000000000001</ib:toIban>
      <ib:toBankCode>G15BBANK</ib:toBankCode>
      <ib:amount>150.25</ib:amount>
      <ib:currency>TRY</ib:currency>
    </ib:InitiateTransferRequest>
  </soapenv:Body>
</soapenv:Envelope>
```

A Postman collection with the happy path and three error cases is in `postman/Group15-Interbank.postman_collection.json`. Its `baseUrl` variable points at localhost; change it to the Render URL for the deployed demo.

## Seed data

| Bank | IBAN | Owner | Balance |
|---|---|---|---|
| G15ABANK | TR150001000000000000000001 | Ali Kaya | 25,000.00 TRY |
| G15ABANK | TR150001000000000000000002 | Elif Demir | 8,400.50 TRY |
| G15ABANK | TR150001000000000000000003 | Deniz Aydin | 3,200.00 EUR |
| G15BBANK | TR150002000000000000000001 | Mehmet Arslan | 12,000.00 TRY |
| G15BBANK | TR150002000000000000000002 | Zeynep Celik | 530.75 TRY |
| G15BBANK | TR150002000000000000000003 | Can Ozturk | 1,000.00 TRY (frozen) |

The seed data is inserted only when the database has no banks.

## Run locally (no Docker needed)

Requires JDK 21. The dev runner starts an embedded Kafka broker and an in-memory H2 database:

```bash
./mvnw spring-boot:test-run -Dspring-boot.test-run.main-class=com.group15.interbank.LocalDevApplication
```

Then open http://localhost:8080 for the UI. The H2 console is at `/h2-console` (JDBC URL `jdbc:h2:mem:interbank`).

To run against a real Kafka and Postgres instead, use `./mvnw spring-boot:run` with `KAFKA_BOOTSTRAP_SERVERS` set and the `cloud` profile (see below).

## Tests

```bash
./mvnw verify                       # 25 JUnit tests + JaCoCo gate (≥ 80% lines)
node --test src/test/js/*.test.mjs  # 22 UI module tests (Node ≥ 20)
```

- **Integration tests:** they use `@EmbeddedKafka` and `MockWebServiceClient`, and drive the full SOAP → DB → Kafka → consumer → DB path, including the dead-letter topic.
- **Coverage report:** `target/site/jacoco/index.html`.
- **TDD evidence:** [docs/tdd-evidence.md](docs/tdd-evidence.md).

## Deploy (Render + Neon + Aiven)

1. **Neon:** create a Postgres database and note the JDBC URL (`jdbc:postgresql://<host>/<db>?sslmode=require`), username and password.
2. **Aiven:** create a free Kafka service, enable *auto-create topics* or leave it to the app (it declares its topics), and download `ca.pem`, `service.cert` and `service.key`.
3. **Render:** New → Blueprint → select this repository. `render.yaml` creates the Docker web service. Fill in the secret env vars in the dashboard:
   - `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`
   - `KAFKA_BOOTSTRAP_SERVERS`
   - `KAFKA_CA_CERT`, `KAFKA_ACCESS_CERT`, `KAFKA_ACCESS_KEY`: paste the PEM file contents.
4. For SASL/SCRAM brokers (or Confluent Cloud), set `SPRING_PROFILES_ACTIVE=cloud,kafka-sasl` and `KAFKA_USERNAME`, `KAFKA_PASSWORD` and `KAFKA_SASL_MECHANISM` (`PLAIN` for Confluent) instead of the certificates.

Health check: `/actuator/health`. Render's free tier sleeps after 15 minutes without traffic, so the first request after a pause takes about a minute.

No secrets are stored in this repository.
