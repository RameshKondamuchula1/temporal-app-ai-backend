# Meenu Backend

AI-powered backend for the **Meenu** seller chatbot.

Stack: **Java 17**, **Spring Boot**, **Temporal**, **LangChain4J**, **OpenAI-compatible ChatModel**, REST + Swagger.


## Architecture

```text
UI / Client
   ├─ POST /start  → returns workflowId immediately (activities run async)
   │                 INVALID / thank-you: no workflow started
   ├─ pause briefly
   └─ GET  /query/{workflowId} → poll until WAITING_FOR_USER_INPUT or COMPLETED

   ├─ POST /signal/{workflowId} → returns immediately (RUNNING ack)
   │                              INVALID: REJECTED, not signaled
   ├─ pause briefly
   └─ GET  /query/{workflowId} → poll until settled

Spring Boot Controller → Temporal SellerWorkflow → Activities (LLM + SellerMaintainance)
```

AppState tracks `processing` so query responses do not expose stale turn results mid-flight.
Cached `products` and reminder counts stay on the workflow until `Thank You` / END.
`NOTIFY` signals send Thymeleaf emails via MailHog (`local_test@seller.com`) and return
`lastNotification` for the UI Notification table.

### REST APIs

| Method | Path | Purpose |
|--------|------|---------|
| `POST` | `/api/workflow/start` | Start workflow async; returns workflow id (or sync reject) |
| `GET` | `/api/workflow/query/{workflowId}` | Read-only state (poll for results) |
| `POST` | `/api/workflow/signal/{workflowId}` | Signal async; returns ack (then poll query) |

Swagger UI: [http://localhost:8082/swagger-ui.html](http://localhost:8082/swagger-ui.html)

## Prerequisites

1. Temporal local stack (from docker-compose):
   ```bash
   cd /Users/koramesh/Downloads/docker-compose-main
   docker compose up -d
   ```
2. MailHog for local email:
   ```bash
   cd /Users/koramesh/Downloads/myrepos/temporal-app-ai-backend
   docker compose -f docker-compose.mailhog.yml up -d
   ```
   SMTP `localhost:1025`, UI [http://localhost:8025](http://localhost:8025), recipient `local_test@seller.com`
3. SellerMaintainance on port `8081`
4. LLM API key — **Anthropic** or OpenAI-compatible (**not** a Cursor API key):
   ```bash
   # Anthropic / Claude
   export MEENU_AI_PROVIDER=anthropic
   export ANTHROPIC_API_KEY=sk-ant-...
   export MEENU_AI_MODEL=claude-3-5-haiku-latest

   # Or OpenAI / OpenRouter / Groq / Ollama
   # export MEENU_AI_PROVIDER=openai
   # export OPENAI_API_KEY=sk-...
   # export MEENU_AI_MODEL=gpt-4o-mini
   # export MEENU_AI_BASE_URL=https://openrouter.ai/api/v1
   ```
   With `MEENU_AI_PROVIDER=auto` (default), an `ANTHROPIC_API_KEY` / `sk-ant-...` key
   selects Anthropic automatically.

## Run

```bash
./mvnw spring-boot:run
```

App listens on **8082**.

## Example prompts

- `Fetch me products status of last 7 days orders` → last 7 days, all statuses
- `Fetch me Last day orders please` → yesterday only
- `Orders of pending delivery` / `Delivery pending` → `IN_TRANSIT` only
- `Pending delivery of Samsung at Amazon` → `IN_TRANSIT` + product Samsung + platform Amazon
- `Pending payment` / `Payment pending of Amazon` → `PENDING_AT_PLATFORM`
- `Pending refund` / `Refund pending of Samsung` → `REFUND_ISSUE_PENDING`
- `Issued refund` / `Refund issued` → `REFUND_ISSUED`
- `Return orders` / `Orders return of Amazon` → `WAITING_FOR_RETURN_PICKUP` + `RETURN_IN_TRANSIT`
- `Return completed` / `Completed return` → `RETUEN_RECEIVED`
- `show last Monday defects products` → `isDefect=true` + last Monday order date
- `show last Monday defects products from Amazon` → defects + Amazon + last Monday
- `show last Monday to Wednesday defects products of Samsung` → defects + Samsung + that range
- `Thank You` / `thanks` → route `END` → "No Problem 😊 How may I further assist you?"
- After loading defects: `Notify Samsung dealer about defects` → email table of `isDefect=true` Samsung rows
- After loading pending payments: `Notify Amazon for pending payments` → email `PENDING_AT_PLATFORM` Amazon rows
- Same notify payload again / `notify again` / `send again` / `resend` → Reminder 2, Reminder 3, …
- `Fetch me Last week orders with payment status pending` → last week + `PENDING_AT_PLATFORM`
- `Pull orders info of status Return` → `RETURN_IN_TRANSIT` + `WAITING_FOR_RETURN_PICKUP`

## Routing decisions (extensible)

Current: `GET_PRODUCTS`, `NOTIFY`, `INVALID`, `END`  
`NOTIFY` uses signal → query (async). Products stay cached until thank-you terminates the workflow.
