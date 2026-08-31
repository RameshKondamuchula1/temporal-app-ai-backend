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
4. LLM API key — **Cursor (via bridge)**, Anthropic, or OpenAI-compatible:
   ```bash
   # Cursor API key (uses standalone OpenAI-compatible wrapper)
   export MEENU_AI_PROVIDER=cursor
   export CURSOR_API_KEY=crsr_...          # from https://cursor.com/dashboard/api
   export MEENU_AI_MODEL=composer-2.5
   # In another terminal, start the bridge:
   #   cd /Users/koramesh/Downloads/myrepos/cursor-openai-bridge && npm install && npm start
   # Bridge URL (default): http://localhost:8464/v1

   # Or Anthropic / Claude
   # export MEENU_AI_PROVIDER=anthropic
   # export ANTHROPIC_API_KEY=sk-ant-...
   # export MEENU_AI_MODEL=claude-3-5-haiku-latest

   # Or OpenAI / OpenRouter / Groq
   # export MEENU_AI_PROVIDER=openai
   # export OPENAI_API_KEY=sk-...
   # export MEENU_AI_MODEL=gpt-4o-mini
   # Optional OpenAI-compatible gateway:
   # export MEENU_AI_BASE_URL=https://openrouter.ai/api/v1

   # Or Ollama (local OpenAI-compatible API — no dedicated ollama provider)
   # ollama pull llama3.2
   # export MEENU_AI_PROVIDER=openai
   # export MEENU_AI_BASE_URL=http://localhost:11434/v1
   # export MEENU_AI_MODEL=llama3.2
   # export OPENAI_API_KEY=ollama   # any non-empty placeholder; Ollama usually ignores it
   ```
   Cursor has **no** official `/v1/chat/completions` API. Meenu uses the standalone
   `cursor-openai-bridge` (`@cursor/sdk` Agent.prompt) as the wrapper.
   Inference still bills to your Cursor plan/usage.
   Ollama is supported the same way as other OpenAI-compatible endpoints: `provider=openai`
   + `MEENU_AI_BASE_URL=http://localhost:11434/v1`.

## Cursor OpenAI bridge

Standalone repo: `/Users/koramesh/Downloads/myrepos/cursor-openai-bridge`

```text
Meenu (LangChain OpenAiChatModel)
   → http://localhost:8464/v1/chat/completions
   → cursor-openai-bridge (@cursor/sdk Agent.prompt + CURSOR_API_KEY)
   → Cursor-hosted models (subscription / usage billing)
```

```bash
cd /Users/koramesh/Downloads/myrepos/cursor-openai-bridge
export CURSOR_API_KEY=crsr_...
npm install && npm start
```

See that project's `README.md` for full steps.

## Multi-provider overview (OpenAI, Claude, Cursor, Ollama)

Cursor AI logic is **separated** from the Meenu service into standalone `cursor-openai-bridge`.
Meenu agents only depend on a LangChain4j `ChatModel` bean (`AiConfig`). Switching providers is
env-only — no agent or workflow changes.

```text
Meenu agents (Routing / Query / Notify / Format)
        │
        ▼
   ChatModel bean (AiConfig)
        │
        ├── provider=openai     → OpenAiChatModel     → OpenAI / OpenRouter / Groq / Ollama (via base-url)
        ├── provider=anthropic  → AnthropicChatModel  → Claude / Anthropic Messages API
        └── provider=cursor     → OpenAiChatModel     → http://localhost:8464/v1
                                                          │
                                                          ▼
                                                cursor-openai-bridge (Node)
                                                          │
                                                          ▼
                                                @cursor/sdk Agent.prompt + CURSOR_API_KEY
```

| Provider | Where logic lives | Bridge needed? | Typical env |
|----------|-------------------|----------------|-------------|
| **OpenAI** | Inside Meenu (`langchain4j-open-ai`) | No | `MEENU_AI_PROVIDER=openai` + `OPENAI_API_KEY` |
| **Claude** | Inside Meenu (`langchain4j-anthropic`) | No | `MEENU_AI_PROVIDER=anthropic` + `ANTHROPIC_API_KEY` |
| **Cursor** | Outside Meenu (`cursor-openai-bridge`) | Yes (`:8464`) | `MEENU_AI_PROVIDER=cursor` + `CURSOR_API_KEY` + bridge running |
| **Ollama** | Inside Meenu (same OpenAI client + local base URL) | No | `MEENU_AI_PROVIDER=openai` + `MEENU_AI_BASE_URL=http://localhost:11434/v1` + model name |

There is **no** dedicated `MEENU_AI_PROVIDER=ollama`. Use the OpenAI-compatible path.

`MEENU_AI_PROVIDER=auto` picks cursor → anthropic → openai from env / key shape (`crsr_` / `sk-ant-` / default OpenAI).

### Why this approach works

- **OpenAI & Claude** use native LangChain4j clients — no Cursor SDK in the Java process.
- **Ollama / OpenRouter / Groq** reuse `OpenAiChatModel` with `MEENU_AI_BASE_URL`.
- **Cursor** has no official `/v1/chat/completions` API, so Meenu talks to the bridge as if it were OpenAI; the bridge wraps `@cursor/sdk`.
- Agents (`RoutingAgent`, `GetProductsQueryParameterAgent`, `NotifyIntentAgent`, `FormatMessageAgent`) are provider-agnostic.

### Ollama setup

```bash
# 1) Install/start Ollama and pull a model
ollama pull llama3.2

# 2) Point Meenu at Ollama's OpenAI-compatible endpoint
export MEENU_AI_PROVIDER=openai
export MEENU_AI_BASE_URL=http://localhost:11434/v1
export MEENU_AI_MODEL=llama3.2          # or mistral, qwen2.5, etc.
export OPENAI_API_KEY=ollama            # any non-empty placeholder

cd /Users/koramesh/Downloads/myrepos/temporal-app-ai-backend
./mvnw spring-boot:run
```

Notes:
- Structured JSON / tool-style agent outputs may be weaker than GPT/Claude depending on the local model.
- Increase `meenu.ai.timeout-seconds` (or env equivalent) if local inference is slow.

### Smoke-test checklist

1. **OpenAI** — start Meenu with OpenAI env; run a status query → products return.
2. **Claude** — same query with Anthropic env → same routing/query agents work.
3. **Cursor** — start bridge (`GET http://localhost:8464/health` OK), then Meenu with Cursor env → chat completions succeed.
4. **Ollama** — Ollama running + model pulled; Meenu with `base-url=http://localhost:11434/v1` → chat completions succeed.
5. Stop the bridge while `provider=cursor` → LLM calls fail (expected). OpenAI/Claude/Ollama still work without the bridge.

**Cursor caveats:** bridge is non-streaming; tool/JSON structured output is adapted in the bridge; latency is usually higher than direct OpenAI/Anthropic.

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
- After loading defects for one brand (e.g. Samsung from Amazon, or Apple last week): `notify` / `notify them` / `notify defects`
  → **dual op**: email **each marketplace** about those defect rows (**Delivery Status** column included),
  then email the **supplier/dealer** (Samsung / Apple) for replacement
- After loading defects across brands: `notify` → platforms + each dealer brand
- After loading pending payments: `notify` / `notify payments` / `email them`
  → fan-out emails to **each marketplace** (Amazon, Flipkart, …; excludes own website)
- After loading pending deliveries (e.g. Amazon only): `notify` / `email them`
  → email each matching platform in the cache (often just Amazon)
- Explicit single target still works: `Notify Samsung dealer about defects`, `Notify Amazon for pending payments`
- `notify again` / `resend` → repeat the same fan-out or single-target grouping
- After notify: assistant shows a multi-email **overview**; open Notification table for per-recipient rows
- `Thank You` / `thanks` → route `END` → "No Problem 😊 How may I further assist you?"
- After loading defects: `Notify Samsung dealer about defects` → email table of `isDefect=true` Samsung rows
- After loading pending payments: `Notify Amazon for pending payments` → email `PENDING_AT_PLATFORM` Amazon rows
- Same notify payload again / `notify again` / `send again` / `resend` → Reminder 2, Reminder 3, …
- `Fetch me Last week orders with payment status pending` → last week + `PENDING_AT_PLATFORM`
- `Pull orders info of status Return` → `RETURN_IN_TRANSIT` + `WAITING_FOR_RETURN_PICKUP`

## Routing decisions (extensible)

Current: `GET_PRODUCTS`, `NOTIFY`, `INVALID`, `END`  
`NOTIFY` uses signal → query (async). Products stay cached until thank-you terminates the workflow.
Short follow-ups (`notify`, `email them`, …) fan out from `lastQueryParams` + cached products:
dealer defects → one email per brand; pending payment/delivery/return → one email per marketplace
(excluding `OWN_WEBSITE`). Query returns `lastNotificationBatch` overview + per-recipient tables.

##Architecture
Meenu agents (Routing / Query / Notify / Format)
        │
        ▼
   ChatModel bean (AiConfig)
        │
        ├── provider=openai     → OpenAiChatModel  → api.openai.com (or any OpenAI-compatible URL)
        ├── provider=anthropic  → AnthropicChatModel → Anthropic Messages API
        └── provider=cursor     → OpenAiChatModel  → http://localhost:8464/v1
                                                      │
                                                      ▼
                                            cursor-openai-bridge (Node)
                                                      │
                                                      ▼
                                            @cursor/sdk Agent.prompt + CURSOR_API_KEY
Agents never know which provider is behind ChatModel. Switching providers is env-only; no agent/workflow changes.

Why separating Cursor works
Provider	Where the logic lives	Why it works
OpenAI
Inside Meenu (langchain4j-open-ai)
Native chat-completions client
Claude
Inside Meenu (langchain4j-anthropic)
Native Anthropic client — not routed through the bridge
Cursor
Outside Meenu (cursor-openai-bridge)
Cursor has no official /v1/chat/completions; the bridge fakes that shape over the SDK
Cursor code (@cursor/sdk, Node, port 8464) is not in the Spring service. Meenu only sees an OpenAI-compatible base URL + API key, same as OpenRouter/Groq/Ollama.

How to run each
OpenAI (bridge not needed):

export MEENU_AI_PROVIDER=openai
export OPENAI_API_KEY=sk-...
export MEENU_AI_MODEL=gpt-4o-mini   # optional
./mvnw spring-boot:run
Claude (bridge not needed):

export MEENU_AI_PROVIDER=anthropic
export ANTHROPIC_API_KEY=sk-ant-...
export MEENU_AI_MODEL=claude-3-5-haiku-latest   # optional
./mvnw spring-boot:run
Cursor (bridge required first):

# Terminal 1
cd /Users/koramesh/Downloads/myrepos/cursor-openai-bridge
export CURSOR_API_KEY=crsr_...
npm start   # :8464
# Terminal 2
export MEENU_AI_PROVIDER=cursor
export CURSOR_API_KEY=crsr_...
export MEENU_AI_MODEL=composer-2.5   # optional
./mvnw spring-boot:run
MEENU_AI_PROVIDER=auto picks cursor → anthropic → openai from env/key shape.

Confirmation (what is validated vs what you should smoke-test)
Confirmed by design/code:

One ChatModel + four AiServices beans — provider swap is isolated in AiConfig
OpenAI and Anthropic use native LangChain4j clients (no Cursor dependency)
Cursor path is still OpenAI client → standalone bridge → SDK
Bridge no longer lives inside the Java repo; Meenu defaults to http://localhost:8464/v1
Smoke-test checklist (with real keys):

OpenAI: chat a status query → products return
Anthropic: same query → same routing/query agents work
Cursor: bridge /health OK, then same chat → completions succeed
Stop the bridge with provider=cursor → Meenu fails LLM calls (expected; OpenAI/Anthropic still fine)
Caveats for Cursor only: bridge is non-streaming; tool/JSON structured output is adapted in the bridge; latency is typically higher than direct OpenAI/Anthropic because of the Agent.prompt path.

Bottom line: OpenAI and Claude talk to Meenu directly. Cursor talks to Meenu only through the separated OpenAI-shaped bridge. That split is sound and keeps the Java service clean.