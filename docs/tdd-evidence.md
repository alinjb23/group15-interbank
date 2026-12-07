# TDD evidence: Interbank Payment Service

**Source plan:** the `/ecc:plan` output from the session that started on 2026-12-06. No `*.plan.md` file was saved; the user journeys below were written during this run.

**How the work was done:** the Java layers were written before `/ecc:tdd-workflow` was invoked, so their tests were written afterwards. To show that the tests still catch real defects, a mutation check (below) stands in for the RED step. The UI modules (`soap.js`, `format.js`) were tested with Node's test runner during the UI build. The folder is not a git repository, so there are no checkpoint commits.

## User journeys

1. As a bank customer, I want to send money to an account at the other bank, so that it arrives and I can prove it arrived.
2. As a sender, I want a transfer to an account that does not exist, or is frozen, to be refunded, so that I never lose money.
3. As an API client, I want invalid or unaffordable requests rejected with a clear fault code, so that I can show the user what went wrong.
4. As an API client, I want to retry a request safely, so that a network timeout never sends the money twice.
5. As an operator, I want every Kafka event audited, and malformed messages parked in a dead-letter topic, so that I can trace and recover.

## Mutation check (RED substitute)

| Mutation | Test that failed | Failure | After restoring |
|---|---|---|---|
| Removed the sender refund from `TransferService.settle` on rejection | `TransferFlowIntegrationTest.unknownDestinationAccountIsRejectedAndSenderRefunded` | expected balance `8400.50`, was `8300.50` | GREEN |

## Test specification

| # | What is guaranteed | Test | Type | Result |
|---|---|---|---|---|
| 1 | A valid transfer goes PENDING → COMPLETED, both balances change and VerifyTransaction reports verified with 2 events | `TransferFlowIntegrationTest` | integration (SOAP + embedded Kafka + H2) | PASS |
| 2 | An unknown destination IBAN is REJECTED and the sender is refunded | same | integration | PASS |
| 3 | A frozen destination account is REJECTED | same | integration | PASS |
| 4 | Insufficient funds → `INSUFFICIENT_FUNDS` Client fault, no debit | same | integration | PASS |
| 5 | Schema violations (bad IBAN, negative amount, limit > 100) → Client fault | same | integration | PASS |
| 6 | Currency mismatch and unknown bank → their fault codes | same | integration | PASS |
| 7 | Same idempotency key replays the transfer; a different payload → `IDEMPOTENCY_CONFLICT` | same | integration | PASS |
| 8 | An unknown transaction id → `TRANSACTION_NOT_FOUND` | same | integration | PASS |
| 9 | Query operations return schema-valid responses; filters and limits apply | same | integration | PASS |
| 10 | A malformed Kafka message lands on `<topic>.dlt` | same | integration | PASS |
| 11 | IBAN lookup, unique IBAN, balance ≥ 0 constraint, optimistic lock | `AccountRepositoryTest` | JPA slice | PASS |
| 12 | Transfer events serialize to and from JSON losslessly | `TransferEventJsonTest` | unit | PASS |
| 13 | Stale PENDING transfers are republished; none → nothing sent | `PendingTransferRepublisherTest` | unit (Mockito) | PASS |
| 14 | Exceptions map to the right fault code and Client/Server side, and internal details are not leaked | `InterbankFaultResolverTest` | unit | PASS |
| 15 | SOAP envelopes are built and escaped correctly; faults, network and HTTP errors are parsed | `src/test/js/soap.test.mjs` (14) | unit (Node) | PASS |
| 16 | Money, IBAN, time and status formatting | `src/test/js/format.test.mjs` (8) | unit (Node) | PASS |

## Commands and results

```
./mvnw verify
  Tests run: 25, Failures: 0, Errors: 0, Skipped: 0
  JaCoCo line coverage: 93.9% (gate 80%, generated JAXB classes excluded)

node --test src/test/js/*.test.mjs
  tests 22, pass 22, fail 0
```

The UI was also checked by hand in a browser with the app running. A transfer completed and verified, an unknown-IBAN transfer was rejected and refunded, and an insufficient-funds fault was displayed. The console showed no errors.

## Known gaps

- There are no automated browser (E2E) tests. The UI flow was checked by hand.
- Nothing has been tested yet against the hosted stack (Neon Postgres, Aiven Kafka over mTLS). The `cloud` and `kafka-*` profiles contain only configuration, and they will be verified at the first deploy.
