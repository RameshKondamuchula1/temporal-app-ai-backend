# Meenu KT — Presentation Outline (for PowerPoint / Google Slides)

Use this outline to paste into PowerPoint or Google Slides if you prefer a `.pptx`.  
Ready-to-present HTML deck: [`Meenu-KT-Presentation.html`](./Meenu-KT-Presentation.html)  
Full KT doc: [`Meenu-System-Overview-KT.md`](./Meenu-System-Overview-KT.md)

**Suggested length:** 10–12 minutes · **14 slides**

---

## Slide 1 — Title
**Meenu Seller Chatbot**  
Knowledge Transfer · HLD + LLD  
UI → Temporal AI backend → Seller API → Notifications

---

## Slide 2 — What is Meenu?
- AI assistant for seller operations
- Natural language queries: orders, delivery, payments, returns, defects
- Table / analytics / CSV in web UI
- Email notifications to dealers & platforms
- Multi-turn state owned by Temporal

---

## Slide 3 — Tech stack
| Layer | Stack | Port |
|-------|--------|------|
| UI | React 19, TypeScript, Vite | 5173 |
| Meenu backend | Java 17, Spring Boot, Temporal, LangChain4j | 8082 |
| Seller API | Spring Boot, JPA, H2 | 8081 |
| Cursor bridge (optional) | Node, Express, Cursor SDK | 8464 |
| Infra | Temporal, MailHog | 7233 / 1025 / 8025 |

---

## Slide 4 — HLD context diagram
```
UI → Meenu (:8082) → Temporal SellerWorkflow
                 ├─ LLM (OpenAI / Claude / Cursor bridge)
                 ├─ SellerMaintainance (:8081)
                 └─ MailHog (emails)
```

---

## Slide 5 — Services provided
- Natural-language order queries
- Durable multi-turn chat
- Table · Analytics · CSV
- Email notify + reminders
- Fan-out (one “notify” → many emails)
- LLM provider switch via env

---

## Slide 6 — How the UI works
1. First message: `POST /start`
2. Follow-ups: `POST /signal/{workflowId}`
3. Poll: `GET /query/{workflowId}`
4. Wait 1.5s, poll every 1s, settle when `processing=false`
5. Render assistant text, products, notification overview

---

## Slide 7 — Temporal orchestration
- Workflow: `SellerWorkflowImpl`
- Task queue: `seller-resolution-queue`
- Activities: Routing, GetProducts, NotifyEmail
- Agents: Routing, QueryParams, Format, NotifyIntent
- Products cached until Thank You / END

---

## Slide 8 — Per-turn LLD
```
beginTurn → route
  GET_PRODUCTS → LLM params → Seller API → format reply
  NOTIFY → intent → fan-out emails → overview
  INVALID / END → canned reply; END clears cache
```

---

## Slide 9 — AppState (durable)
- Control: processing, waitingForUserInput, endWorkflow
- Chat: user / previous messages, assistantMessage
- Products: products, lastQueryParams
- Notify: lastNotifyIntent, lastNotificationBatch, reminderLedger

---

## Slide 10 — Notifications highlight
- Short follow-ups: notify / email them / notify defects
- Defects → platforms (Delivery Status) **+** supplier
- Pending payments → each marketplace (skip own website)
- notify again → Reminder 2, 3…
- UI Notification overview with tabs

---

## Slide 11 — LLM providers
| Provider | Wiring |
|----------|--------|
| OpenAI | LangChain OpenAiChatModel |
| Anthropic | LangChain AnthropicChatModel |
| Cursor | OpenAI client → bridge :8464 → Cursor SDK |

Agents stay the same; `AiConfig` switches providers.

---

## Slide 12 — Local bring-up order
1. Temporal  
2. MailHog  
3. SellerMaintainance (:8081)  
4. Optional Cursor bridge (:8464)  
5. Meenu backend (:8082)  
6. UI (:5173)

---

## Slide 13 — Day-1 mental model
> UI is a thin poller. Temporal owns conversation. Activities do I/O. Agents interpret language. Seller API is data. MailHog is notify sink. Cursor bridge is optional OpenAI-shaped sidecar.

Point people to `docs/Meenu-System-Overview-KT.md`.

---

## Slide 14 — Q&A
Thanks · Questions?

---

### How to turn this into a PPT quickly
1. Open Google Slides or PowerPoint  
2. Create 14 blank slides  
3. Copy each section title + bullets  
4. Optional: open `Meenu-KT-Presentation.html` in a browser → screenshot diagrams / dark theme for visuals  
5. Or present the HTML directly (Arrow keys / **F** fullscreen)
