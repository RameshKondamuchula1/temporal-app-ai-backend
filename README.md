# Meenu Backend

AI-powered backend for the **Meenu** seller chatbot.

Stack: **Java 17**, **Spring Boot**, **Temporal**, **LangChain4J**, **OpenAI-compatible ChatModel**, REST + Swagger.


## Architecture

```text
User (REST API)
   ↓
Spring Boot Controller
   ↓
Temporal Workflow (SellerWorkflow)
   ↓
Activities (Seller APIs + LLM Agents via LangChain4J)
   ↓
Products Resolutions (fetch reports via SellerMaintainance)
```

### REST APIs

| Method | Path | Purpose |
|--------|------|---------|
| `POST` | `/api/workflow/start` | Start workflow from NL query |
| `GET` | `/api/workflow/query/{workflowId}` | Read-only state |
| `POST` | `/api/workflow/signal/{workflowId}` | Resume with user input |

Swagger UI: [http://localhost:8082/swagger-ui.html](http://localhost:8082/swagger-ui.html)

## Prerequisites

1. Temporal local stack (from docker-compose):
   ```bash
   cd /Users/koramesh/Downloads/docker-compose-main
   docker compose up -d
   ```
2. SellerMaintainance on port `8081`
3. OpenAI API key:
   ```bash
   export OPENAI_API_KEY=sk-...
   export MEENU_AI_MODEL=gpt-4o-mini
   ```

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
- `Fetch me Last week orders with payment status pending` → last week + `PENDING_AT_PLATFORM`
- `Pull orders info of status Return` → `RETURN_IN_TRANSIT` + `WAITING_FOR_RETURN_PICKUP`

## Routing decisions (extensible)

Current: `GET_PRODUCTS`, `INVALID`, `END`  
`Thank You` / goodbye completes the workflow (`END`). The next user message starts a new workflow.  
Designed so future actions (notify platform/supplier, generate reports) can be added to the routing enum + workflow switch.
