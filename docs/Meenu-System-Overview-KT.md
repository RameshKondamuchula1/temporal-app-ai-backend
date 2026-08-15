# Meenu Seller Chatbot — System Overview (HLD + LLD)

**Audience:** New joiners / KT  
**Scope:** UI → Meenu Temporal AI backend → SellerMaintainance → optional Cursor bridge  
**Last updated:** August 2026

---

## 1. What is Meenu?

**Meenu** is an AI-powered seller operations chatbot. Sellers ask in natural language about orders (delivery, payments, returns, defects) across marketplaces. Meenu:

1. Interprets the request with LLM agents  
2. Fetches order reports from the seller data service  
3. Shows table / analytics / CSV in the web UI  
4. Can **notify** dealers and platforms by email (including multi-email fan-out from short follow-ups like “notify”)

Conversation state is durable in a **Temporal workflow** so multi-turn chat (fetch → notify → notify again → thank you) works across async API calls.

---

## 2. Repository map

| Repo | Role | Default port |
|------|------|--------------|
| `menu-web-ui` | React chat UI + landing dashboard | `5173` |
| `temporal-app-ai-backend` | Meenu Spring Boot + Temporal + LangChain4j | `8082` |
| `SellerMaintainance` | Seller order report API (JPA / H2) | `8081` |
| `cursor-openai-bridge` | Optional OpenAI-compatible proxy over Cursor SDK | `8464` |

Supporting local infra:

| Dependency | Port | Purpose |
|------------|------|---------|
| Temporal | `7233` | Workflow engine |
| MailHog | SMTP `1025`, UI `8025` | Local email capture |

---

## 3. High-Level Design (HLD)

### 3.1 Context diagram

```text
┌──────────────────┐     start / signal / query      ┌────────────────────────────┐
│  menu-web-ui     │ ───────────────────────────────► │  temporal-app-ai-backend   │
│  (React :5173)   │ ◄─────────────────────────────── │  (Spring Boot :8082)       │
└──────────────────┘     AppState snapshot            │                            │
                                                      │  ┌──────────────────────┐  │
                                                      │  │ Temporal Worker      │  │
                                                      │  │ SellerWorkflow       │  │
                                                      │  │ Activities           │  │
                                                      │  └──────────┬───────────┘  │
                                                      └─────────────┼──────────────┘
                                    ┌───────────────────────────────┼───────────────────────────────┐
                                    ▼                               ▼                               ▼
                         ┌──────────────────┐            ┌──────────────────┐            ┌──────────────────┐
                         │ LLM ChatModel    │            │ SellerMaintain.  │            │ MailHog SMTP     │
                         │ OpenAI / Claude  │            │ :8081 getReport  │            │ :1025 / :8025    │
                         │ or Cursor bridge │            └──────────────────┘            └──────────────────┘
                         │ :8464 (optional) │
                         └──────────────────┘
```

### 3.2 Design principles

| Principle | How Meenu applies it |
|-----------|----------------------|
| **Async chat turns** | Start/signal return immediately; UI polls query |
| **Durable conversation** | Temporal workflow holds `AppState` until thank-you / timeout |
| **Thin UI** | UI does not own business logic; it polls and renders |
| **Agents for language only** | LLMs route / extract / format; Java owns orchestration & side effects |
| **Provider-agnostic LLM** | One `ChatModel` bean; OpenAI / Anthropic / Cursor via env |
| **Cached products for notify** | Notify uses already-loaded rows (no refetch required for short “notify”) |

### 3.3 End-to-end user journey

```text
User opens Meenu Dashboard → reads platforms / statuses / notify context
  → opens chat bubble
  → "show defects of Samsung from Amazon"
       POST /start → Temporal workflow → GET_PRODUCTS → Seller API
       UI polls GET /query until products ready → Table / Analytics / CSV
  → "notify"
       POST /signal → NOTIFY → fan-out emails (platforms + Samsung dealer)
       UI polls → Notification overview
  → "Thank You"
       signal END → cache cleared → workflow completes
```

---

## 4. Tech stack

### 4.1 Web UI (`menu-web-ui`)

- **Language:** TypeScript  
- **UI:** React 19  
- **Build:** Vite 8  
- **Styling:** plain CSS (`App.css`)  
- **API client:** `fetch` via `src/api/workflowApi.ts`  
- **Dev proxy:** `/api` → `http://localhost:8082`  
- **Session:** `sessionStorage` (≈10 min idle TTL)

Key UI pieces:

| File | Responsibility |
|------|----------------|
| `App.tsx` | Landing dashboard (platforms, brands, statuses, notify KT) |
| `MeenuChatbot.tsx` | Chat panel, start/signal/query loop |
| `ProductTableView.tsx` / `ProductAnalyticsView.tsx` | Product results |
| `NotificationTableView.tsx` | Multi-email notification overview |
| `utils/friendlyError.ts` | User-friendly errors by HTTP/network code |

### 4.2 Meenu backend (`temporal-app-ai-backend`)

- **Language:** Java 17  
- **Framework:** Spring Boot 3.5  
- **Orchestration:** Temporal (Spring Boot starter)  
- **AI:** LangChain4j (`openai`, `anthropic`)  
- **Mail:** Spring Mail + Thymeleaf templates  
- **API docs:** springdoc / Swagger UI `:8082/swagger-ui.html`

### 4.3 Seller API (`SellerMaintainance`)

- **Language:** Java 17 / Spring Boot 3.5  
- **Persistence:** JPA + H2 in-memory  
- **API:** `GET /api/seller/getReport`  
- **Swagger:** `:8081/swagger-ui.html`

### 4.4 Cursor bridge (`cursor-openai-bridge`) — optional

- **Runtime:** Node.js ≥ 22.13  
- **HTTP:** Express OpenAI-shaped `/v1/chat/completions`  
- **Engine:** `@cursor/sdk` `Agent.prompt` + `CURSOR_API_KEY`

---

## 5. Services the system provides

| Service | Consumer | Description |
|---------|----------|-------------|
| **Natural-language order query** | Seller via chat | Maps text → filters → product/order reports |
| **Multi-turn conversation** | Chat UI | Same workflow id across follow-ups |
| **Table / analytics / CSV** | Chat UI | Render and export loaded products |
| **Email notifications** | Chat UI + MailHog | Dealer defects, platform defects/delivery, pending payment/return |
| **Notify fan-out** | Chat UI | One short “notify” → many emails + overview |
| **Reminders** | Chat UI | “notify again” → Reminder 2, 3… |
| **LLM provider switch** | Ops / env | OpenAI, Anthropic, or Cursor without agent code changes |
| **Seller report API** | Meenu backend | Filtered order search for the AI layer |

---

## 6. Low-Level Design (LLD)

### 6.1 REST contracts (Meenu)

Base: `http://localhost:8082`

| Method | Path | Behavior |
|--------|------|----------|
| `POST` | `/api/workflow/start` | Validate + start workflow async; return `workflowId` quickly. Sync responses for INVALID / thank-you END / NOTIFY-without-data (no workflow). |
| `POST` | `/api/workflow/signal/{workflowId}` | Signal next user message; ack `RUNNING` or `REJECTED`. |
| `GET` | `/api/workflow/query/{workflowId}` | Read-only snapshot: status, assistant text, products, notifications, flags. |

**UI polling rules** (`workflowApi.ts`):

1. After start/signal with a workflow id → wait **1.5s**  
2. Poll query every **1s**  
3. Stop when settled (`processing=false` and waiting / completed / rejected) or **90s** timeout  

### 6.2 Seller report API

`GET http://localhost:8081/api/seller/getReport`

Typical query params: `fromDate`, `toDate`, `productName`, `platformName`, `deliveryStatus`, `paymentStatus`, `isDefect`, `page`, `size`.

Meenu maps LLM-extracted `ProductQueryParams` → this API via `SellerMaintenanceClient`.

### 6.3 Domain enums (shared concepts)

| Concept | Examples |
|---------|----------|
| Platforms | `AMAZON`, `FLIPKART`, `MEESHO`, `INDIAMART`, `OWN_WEBSITE` |
| Delivery | `IN_TRANSIT`, `DELIVERED`, `UNDELIVRED`, return pickup / in transit / received |
| Payment | `PENDING_AT_PLATFORM`, `RECEIVED`, refund pending / issued / completed |
| Routing | `GET_PRODUCTS`, `NOTIFY`, `INVALID`, `END` |
| Notify kinds | `DEALER_DEFECTS`, `PLATFORM_DEFECTS`, `PLATFORM_PENDING_PAYMENT`, `PLATFORM_PENDING_DELIVERY`, `PLATFORM_PENDING_RETURN` |

### 6.4 `AppState` (durable workflow state)

Important fields:

| Field | Role |
|-------|------|
| `userMessage` / `previousUserMessage` / `previousMessage` | Turn context for agents |
| `assistantMessage` | Reply shown in UI |
| `processing` | True while activities run (UI must not trust mid-flight data) |
| `waitingForUserInput` / `endWorkflow` | Lifecycle flags |
| `routingDecision` | Last route enum |
| `products` | Cached reports until END |
| `lastQueryParams` | Last GET_PRODUCTS filters (drives contextual notify) |
| `lastNotifyIntent` | For “notify again” |
| `lastNotification` / `lastNotificationBatch` | UI notification views |
| `reminderLedger` | Fingerprint → reminder number |

---

## 7. Temporal orchestration (agents & activities)

### 7.1 Workflow identity

| Item | Value |
|------|--------|
| Interface | `SellerWorkflow` |
| Impl | `SellerWorkflowImpl` |
| Task queue | `seller-resolution-queue` |
| Start method | `startSellerWorkflow` |
| Signal | `userSignal(AppState)` |
| Query | `queryWorkflow()` |
| Execution timeout | ~20 minutes |

### 7.2 Activities

| Activity | Purpose | Downstream |
|----------|---------|------------|
| `RoutingActivity` | Decide next action | `QueryValidationService` + `RoutingAgent` |
| `GetProductsActivity` | Fetch & format products | `ProductQueryAdapter` → query agent + format agent + seller client |
| `NotifyEmailActivity` | Send notification emails | `EmailNotificationService` + `NotifyIntentAgent` |

Activities run **outside** the workflow sandbox (normal Spring beans), so they can call HTTP, LLM, and SMTP.

### 7.3 Agents (LangChain4j AiServices)

| Agent | Job |
|-------|-----|
| `RoutingAgent` | Map user text → `GET_PRODUCTS` / `NOTIFY` / `INVALID` / `END` |
| `GetProductsQueryParameterAgent` | Extract dates, platform, brand, delivery/payment, `isDefect` |
| `FormatMessageAgent` | Human-readable product summary for chat |
| `NotifyIntentAgent` | Extract notify kind / brand / platform / fan-out flags |

All agents share one `ChatModel` from `AiConfig`.

### 7.4 Per-turn sequence (LLD)

```text
beginTurn(incoming)
  processing = true
  keep products / lastQueryParams / reminderLedger

RoutingActivity.route(appState)
  → RoutingDecision

switch decision:
  GET_PRODUCTS:
      GetProductsActivity
        → GetProductsQueryParameterAgent.extract(...)
        → SellerMaintenanceClient.getReport(...)
        → FormatMessageAgent.format(...)
        → set products + lastQueryParams + assistantMessage

  NOTIFY:
      NotifyEmailActivity
        → resolve intent (short “notify” / LLM / notify again)
        → expandTargets (fan-out)
        → send emails (Thymeleaf + JavaMail)
        → set lastNotificationBatch + overview assistantMessage

  INVALID:
      canned apology + suggestions

  END:
      clear conversation cache
      thank-you / new-session message
      endWorkflow = true

processing = false
await next signal (unless ended)
```

### 7.5 Why Temporal here?

- **Durable multi-turn state** without a custom session DB  
- **Async ack** for start/signal while work continues on the worker  
- **Clear separation:** workflow = orchestration; activities = I/O  
- **Timeouts / retries** policy hooks for activity failures  

---

## 8. Notification design (important product behavior)

### 8.1 Short follow-ups

After products are loaded, phrases like:

`notify`, `notify them`, `notify defects`, `send email`, `email them`, `notify payments`, …

are routed to **NOTIFY** and resolved from **cached products + `lastQueryParams`**, not from a new seller fetch.

### 8.2 Fan-out rules (summary)

| Prior context | Short notify does |
|---------------|-------------------|
| Defects (e.g. Samsung @ Amazon, Apple last week) | **Dual op:** email each marketplace (`PLATFORM_DEFECTS` + Delivery Status column) **and** email supplier (`DEALER_DEFECTS`) |
| Pending payments | Email each marketplace (`PLATFORM_PENDING_PAYMENT`); skip `OWN_WEBSITE` |
| Pending deliveries / returns | Email each matching platform |
| Explicit “Notify Samsung dealer…” | Single target (no dual) |
| `notify again` | Resend same grouping; Reminder N+1 |

Overview text + `lastNotificationBatch` power the UI Notification overview (tabs per recipient).

Templates:

- `templates/email/dealer-defect.html`  
- `templates/email/platform-defect.html`  
- `templates/email/platform-pending.html`  

Local recipient: `local_test@seller.com` (MailHog).

---

## 9. LLM providers

Configured in `AiConfig` / `application.yml` / env:

| Provider | Env | Notes |
|----------|-----|-------|
| OpenAI | `MEENU_AI_PROVIDER=openai`, `OPENAI_API_KEY` | Native LangChain OpenAI client |
| Anthropic | `MEENU_AI_PROVIDER=anthropic`, `ANTHROPIC_API_KEY` | Native Anthropic client |
| Cursor | `MEENU_AI_PROVIDER=cursor`, `CURSOR_API_KEY` | OpenAI client → `http://localhost:8464/v1` |
| auto | key shape / env presence | cursor → anthropic → openai |

**Cursor note:** Cursor API keys are not a public chat-completions API. The standalone bridge adapts SDK `Agent.prompt` into OpenAI shape. Default model in bridge/Meenu is often `composer-2.5` (override with `MEENU_AI_MODEL` / `CURSOR_BRIDGE_MODEL`, e.g. `grok-4.6`).

---

## 10. Package / class map (backend)

```text
com.meenu
├── controller/WorkflowController.java
├── service/
│   ├── WorkflowService.java          # start / signal / query facade
│   ├── QueryValidationService.java   # pre-start/signal routing gate
│   └── EmailNotificationService.java # notify resolve + fan-out + SMTP
├── workflow/
│   ├── SellerWorkflow.java
│   └── SellerWorkflowImpl.java       # Temporal turn loop
├── activity/
│   ├── RoutingActivity(+Impl)
│   ├── GetProductsActivity(+Impl)
│   └── NotifyEmailActivity(+Impl)
├── agent/
│   ├── RoutingAgent.java
│   ├── GetProductsQueryParameterAgent.java
│   ├── FormatMessageAgent.java
│   └── NotifyIntentAgent.java
├── adapter/ProductQueryAdapter.java
├── client/SellerMaintenanceClient.java
├── config/AiConfig.java
└── model/AppState.java, NotificationModels.java, enums/*
```

---

## 11. Local runbook (day-1)

```bash
# 1) Temporal (your docker-compose stack)
# 2) MailHog
cd /Users/koramesh/Downloads/myrepos/temporal-app-ai-backend
docker compose -f docker-compose.mailhog.yml up -d

# 3) Seller API
cd /Users/koramesh/Downloads/myrepos/SellerMaintainance
./mvnw spring-boot:run          # :8081

# 4) Optional Cursor bridge
cd /Users/koramesh/Downloads/myrepos/cursor-openai-bridge
export CURSOR_API_KEY=crsr_...
npm start                       # :8464

# 5) Meenu backend
cd /Users/koramesh/Downloads/myrepos/temporal-app-ai-backend
export MEENU_AI_PROVIDER=cursor   # or openai / anthropic
export CURSOR_API_KEY=crsr_...    # if cursor
./mvnw spring-boot:run            # :8082

# 6) UI
cd /Users/koramesh/Downloads/myrepos/menu-web-ui
npm run dev                       # :5173
```

**Smoke test**

1. UI → `show last Monday defects products from Amazon` → products appear  
2. `notify` → MailHog shows platform + dealer emails; UI shows overview  
3. `Thank You` → chat ends cleanly  

---

## 12. Debugging tips

| Symptom | Check |
|---------|--------|
| UI timeout / friendly “Unable to serve…” | Backend up? Temporal up? Network to `:8082`? |
| Empty products | Seller `:8081` up? Date range / filters? Seed data? |
| Notify says fetch first | Products not cached (new workflow / END cleared state) |
| Cursor failures | Bridge `:8464/health`, `CURSOR_API_KEY`, model id allowed for key |
| No emails | MailHog running? Check `:8025` |
| Stale chat reply | Ensure UI waits until `processing=false` |

---

## 13. Mental model (one paragraph)

The **UI is a thin async poller**. **Temporal** owns multi-turn state and orchestration. **Activities** perform I/O (LLM, seller HTTP, SMTP). **Agents** only interpret language. **SellerMaintainance** is the system of record for order rows. **MailHog** is the local notify sink. **Cursor bridge** is an optional sidecar so Cursor keys look like OpenAI to LangChain4j.

---

## 14. Related docs

- Backend README: `temporal-app-ai-backend/README.md`  
- Cursor bridge README: `cursor-openai-bridge/README.md`  
- Presentation slides: [`Meenu-KT-Presentation.html`](./Meenu-KT-Presentation.html)  
- Slide outline for PowerPoint/Google Slides: [`Meenu-KT-Presentation-Outline.md`](./Meenu-KT-Presentation-Outline.md)

---

*End of KT document.*
