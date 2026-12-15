<div align="center">

# HomeSpace Payment Service

**SePay and Ethereum Sepolia payments for HomeSpace landlord memberships and listing credits.**

**English** · [Tiếng Việt](README.vi.md)

[![Build](https://github.com/homespace-platform/hs-payment-service/actions/workflows/publish-image.yml/badge.svg?branch=master)](https://github.com/homespace-platform/hs-payment-service/actions/workflows/publish-image.yml)
![Java 21](https://img.shields.io/badge/Java-21-2563eb?style=flat-square)
![Spring Boot 4.1](https://img.shields.io/badge/Spring_Boot-4.1-2563eb?style=flat-square)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-2563eb?style=flat-square)
![Web3j](https://img.shields.io/badge/Web3j-4.14-2563eb?style=flat-square)

[Architecture](#architecture) · [Quick start](#quick-start) · [Settlement](#settlement) · [Deployment](#deployment) · [Saga walkthrough (VI)](docs/MEMBERSHIP_PAYMENT_SAGA.md)

</div>

## Architecture

[Core API](https://github.com/homespace-platform/hs-core-api) calls this private Spring Boot service to sign checkout requests, verify payments and record settlement. Core owns pricing, orders, listing credits and receipts. Rent and deposits between landlords and tenants stay in Core.

```mermaid
flowchart LR
    S["SePay"] -->|"IPN via Gateway"| C["Core API"]
    C <-->|"HTTP · 8086"| P["Payment Service"]
    P <-->|"JSON-RPC"| E["Ethereum Sepolia"]
    P --> D[("homespace_payment")]
    C --> B[("homespace_core")]
    C -->|"Outbox"| K["Kafka"]
    K --> N["Notification"]
    N -.->|"ACK"| C
    classDef service fill:#1d4ed8,stroke:#1e40af,color:#fff
    class P service
```

| Integration | Payment Service | Core API |
|---|---|---|
| SePay | Signs the checkout form and checks the IPN secret | Receives the callback through Gateway and checks the order, status, currency and amount |
| Ethereum Sepolia | Verifies wallet ownership, signs quotes and checks transactions on-chain | Stores the quote and records the transaction hash when granting credits |
| Settlement | Binds a provider transaction to one order and Saga | Coordinates retries, activation and manual refunds |

## Quick start

Use **JDK 21**, the included Maven Wrapper and a local PostgreSQL database named `homespace_payment`. Run these commands in PowerShell from the repository root.

```powershell
if (!(Test-Path -LiteralPath .env)) { Copy-Item -LiteralPath .env.example -Destination .env }
```

Fill in `.env` with development credentials using the [configuration template](.env.example). Set `JPA_DDL_AUTO=update` for initial setup. Use the same random `PAYMENT_INTERNAL_SECRET` of at least 32 characters in both services. In Core, set `PAYMENT_SERVICE_URL=http://127.0.0.1:8086`.

```powershell
.\mvnw.cmd verify
.\mvnw.cmd spring-boot:run
```

In a second terminal, run `Invoke-RestMethod http://127.0.0.1:8086/health`. The expected response is `UP`. This endpoint checks the application only. It does not contact SePay or the Ethereum network.

## Settlement

Every internal POST requires `X-Payment-Secret`. The public SePay callback remains at `/api/v1/membership/sepay/ipn` through Gateway.

| Internal POST route | Purpose |
|---|---|
| `/internal/v1/sepay/checkout` · `/internal/v1/sepay/authenticate` | Sign a form or validate the provider's `X-Secret-Key` |
| `/internal/v1/eth/challenge` · `/internal/v1/eth/quote` | Request a wallet signature and issue a signed quote |
| `/internal/v1/eth/verify` · `/internal/v1/eth/finalized-unpaid` | Check a transaction or confirm a quote is finalized and unpaid |
| [`/internal/v1/settlements`](src/main/java/com/hs/payment/settlement/SettlementController.java) | Record one of the transitions below |

- **Activation** · `RESERVED → APPLIED`
- **Compensation** · `RESERVED → REFUND_REQUIRED → REFUNDED` after an admin confirms an external refund.

Repeating the current command with the same identifiers and amount is safe. A mismatched transaction or backward transition returns HTTP 409. If a wallet challenge was consumed, request a new signature. If ETH was already sent, retry verification with the original transaction hash.

Payment owns `membership_eth_wallet_challenges` and `provider_membership_settlements` in `homespace_payment`. Core owns `membership_eth_quotes` in `homespace_core`. Each service commits its own transactions.

## Integration tests

The default verification runs offline tests. To include [ProviderPostgresTest](src/test/java/com/hs/payment/ProviderPostgresTest.java), use a **disposable** PostgreSQL database named `provider_test` on loopback with the test account `postgres` and password `local-test`. Hibernate uses `create-drop`.

```powershell
$env:HS_PROVIDER_TEST_URL = 'jdbc:postgresql://127.0.0.1:55491/provider_test'
try { .\mvnw.cmd verify } finally { Remove-Item Env:HS_PROVIDER_TEST_URL }
```

## Deployment

1. [GitHub Actions](.github/workflows/publish-image.yml) builds the [Dockerfile](Dockerfile) and publishes `nvminh162/hs-payment-service` using `DOCKERHUB_USERNAME` and `DOCKERHUB_TOKEN`. Set `PAYMENT_IMAGE` to the image tagged with the commit SHA.
2. Load [production Compose](compose.production.yml) and the private production variables in Dokploy. Keep port 8086 internal on `hs-network`. Core uses `http://hs-payment-service:8086` via Docker DNS. No public domain or Eureka registration is needed.
3. Move the five `PAYMENT_SEPAY_*` and four `PAYMENT_ETH_*` settings to Payment. Keep the authorized Sepolia signer and leave `CONTRACT_DOCUMENT_REGISTRY_*` in Core. Never commit credential files.
4. Start Payment and Notification before upgrading Core. Use `update` with schema creation privileges initially, then `validate` once the tables match. Preserve unexpired challenges during migrations.
5. For rollback, check pending settlements and restore the prior Core image, Compose and configuration before stopping Payment. Preserve pending orders and settlement records.

[Presentation diagram (VI)](docs/MEMBERSHIP_PAYMENT_PRESENTATION.md) · [Operations and recovery (VI)](docs/MEMBERSHIP_PAYMENT_REFERENCE.md)
