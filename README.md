# Poltergeist — Autonomous WhatsApp Deal Engine

Poltergeist is a Spring Boot 4.2 / Java 21 CRM and deal-pipeline engine for small businesses running on WhatsApp. It ingests Meta WhatsApp Cloud API webhooks into an Upstash Redis Stream, extracts structured deal state and reply drafts with Gemini via Spring AI, persists deals and 768-dimensional `pgvector` embeddings in Neon PostgreSQL, and serves a live-polling Kanban dashboard with Thymeleaf, HTMX, and Tailwind CSS.

## Architecture

```text
WhatsApp Cloud API / Live Simulator
        │
        ▼ (HMAC-SHA256 verified)
WebhookController (/api/webhooks/whatsapp)
        │
        ▼ (PostgreSQL afterCommit)
IngestionService ──► Neon PostgreSQL (inbound_events)
        │
        ▼
Upstash Redis Stream (poltergeist:inbound)
        │
        ▼ (Consumer Group: poltergeist-workers)
InboundEventWorker
        │
        ▼
DealStateEngine ──► AiExtractionService (Gemini + 768-dim Embeddings)
        │
        ├──► Neon PostgreSQL (customers, deals, messages + pgvector, audit_logs)
        └──► Dashboard & Deal Thread UI (Thymeleaf + HTMX 5s polling)
```

## Tech Stack

- **Runtime & Framework**: Java 21 (Virtual Threads), Spring Boot 4.2.0, Maven (`./mvnw`)
- **Database**: Neon PostgreSQL + `pgvector` (Hibernate `ddl-auto=validate`)
- **Streaming**: Upstash Redis Streams (`StringRedisTemplate` + `StreamMessageListenerContainer`)
- **AI**: Spring AI 2.1.0 (Google GenAI chat `gemini-3.5-flash-lite` + 768-dim embeddings)
- **UI**: Thymeleaf, HTMX `2.0.4`, Tailwind CSS CDN (zero frontend build step)
- **Messaging**: Meta WhatsApp Cloud API (`v22.0`)

## Features

- **Idempotent Webhook Ingestion**: Verifies `X-Hub-Signature-256` (`HmacSHA256`), persists `InboundEvent`, and publishes to `poltergeist:inbound` only after PostgreSQL transaction commit.
- **Autonomous Deal State Engine**: Upserts `Customer` and active `Deal`, generates structured `ChatAnalysisResult`, and applies `>= 0.75` confidence guardrails before mutating deal stage or amount, recording every change in `audit_logs`.
- **3-Column Live Kanban Board**: Groups deals into `NEW_INQUIRY`, `QUOTED`, and `WON_PAID`, auto-refreshing every 5 seconds via HTMX (`GET /fragments/board`).
- **Semantic Search**: Natural-language search across message embeddings (`pgvector` cosine distance `<=>`) at `GET /search`.
- **Human-in-the-Loop Replies**: Deal thread view (`GET /deals/{id}`) pre-fills Gemini's `suggestedReply` and sends approved replies via `WhatsAppOutboundService` (with graceful local fallback if Meta sandbox delivery fails).
- **24-Hour SLA Monitor**: `WindowMonitorJob` runs every 15 minutes to flag unreplied deals whose 24-hour WhatsApp service window expires within 4 hours.
- **Live WhatsApp Simulator**: Collapsible panel on `/` with one-click presets (`POST /simulator/inject`) to test the full Redis → Gemini → PostgreSQL → Kanban pipeline without external webhooks.

## Environment Variables

Create `backend/.env` with your credentials:

```properties
DB_URL=jdbc:postgresql://<neon-host>/<db>?sslmode=require&channelBinding=require
DB_USER=<postgres-user>
DB_PASS=<postgres-password>
REDIS_URL=rediss://default:<token>@<upstash-host>:6379
GEMINI_API_KEY=<google-genai-api-key>
WA_VERIFY_TOKEN=<webhook-verify-token>
WA_APP_SECRET=<meta-app-secret>
WA_ACCESS_TOKEN=<meta-access-token>
WA_PHONE_NUMBER_ID=<meta-phone-number-id>
```

## Running Locally

From the `backend/` directory:

```bash
./mvnw spring-boot:run
```

Open `http://localhost:8080` in your browser, expand **Live WhatsApp Simulator**, and click any preset to watch the deal appear on the Kanban board.

To run tests:

```bash
./mvnw test
```

## Docker Deployment

A multi-stage `Dockerfile` is included in `backend/` (tuned for 512MB containers with `-XX:+UseSerialGC -Xmx384m -Xss512k`):

```bash
docker build -t poltergeist-backend ./backend
docker run -p 8080:8080 --env-file ./backend/.env poltergeist-backend
```
