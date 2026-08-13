# WhatsFlow — Current State Analysis

**Date:** 2026-08-09  
**Scope:** Existing monorepo `whatsapp-cloud-api-poc` (WhatsFlow SaaS + Altitude Labs Meta POC)  
**Rule:** Analyze first; reuse working code; do not rewrite from scratch.

---

## 1. Existing architecture

Two parallel backends share port **8080** by default (cannot run together without reconfiguration):

| Stack | Location | Purpose |
|-------|----------|---------|
| **WhatsFlow SaaS** | `whatsflow/apps/api` (Spring Boot 3.5, Java 21) + `whatsflow/apps/web` (Angular) | Multi-tenant SaaS console, Demo Mode, mock WhatsApp |
| **Altitude Labs POC** | `src/main/java/com/example/whatsapp` | Proven **real Meta Cloud API** send/webhook to `+91 7506426501` |

Frontend (`whatsflow/apps/web`) points at `http://localhost:8080/api` and expects **WhatsFlow**, not the root POC.

```
Angular WhatsFlow UI
        │
        ▼
WhatsFlow API (/api/v1/**) ──┬── MockWhatsAppProvider (default local)
                             └── MetaCloudProvider (when whatsapp.provider=meta)
```

Root POC (separate process) already implements template send + inbound webhook + auto-reply for Altitude Labs.

---

## 2. Existing modules (WhatsFlow API)

| Package | Status |
|---------|--------|
| `identity` | Auth register/login/refresh, JWT, refresh tokens |
| `company` / `onboarding` | Company profile, wizard, Embedded Signup placeholder |
| `customer` | CRUD + opt-in/out/blacklist |
| `conversation` / `message` | Inbox list, assign, outbound text/template |
| `campaign` | Create/schedule/pause/resume/cancel (no recipient send loop) |
| `whatsapp` | Account entity + Mock + Meta providers |
| `webhook` | Meta verify + status updates only |
| `demo` | Seed + catalog + scenario stubs |
| `ai` / `rag` / `chatbot` | Mock/real provider SPI |
| `forms` / `billing` / `reports` / `dashboard` | Partial / demo-backed |

---

## 3. Existing APIs (WhatsFlow)

Documented under context path `/api`:

- Auth: `/v1/auth/register|login|refresh`
- Customers: `/v1/customers`
- Conversations: `/v1/conversations`, `/{id}/messages`, `/{id}/assign`
- Messages: `/v1/messages/text`, `/v1/messages/template`
- Campaigns: `/v1/campaigns` + lifecycle
- WhatsApp: `/v1/whatsapp/account`
- Webhooks: `GET|POST /v1/webhooks/meta/whatsapp`
- Demo: `/v1/demo/status|catalog|scenarios/{id}/run`
- Dashboard, AI, RAG, onboarding, forms, billing plans

**Missing vs master prompt:**  
`POST /v1/demo/whatsapp/send-promo`, `/v1/demo/reset`, customer timeline, leads, tasks, campaign analytics, conversation resolve, real inbound webhook processing.

---

## 4. Existing database entities (JPA)

Present: `Company`, `UserAccount`, `Role`, `Permission`, `RefreshToken`, `WhatsAppAccount`, `Customer`, `Conversation`, `Message`, `Campaign`, `FormDefinition`, `WebhookEvent`.

Flyway SQL also defines (no/partial JPA): `campaign_recipients`, tags/groups, media, form submissions, automations, billing, notifications, audit_logs, AI/RAG tables.

---

## 5. Existing WhatsApp implementation

| Capability | WhatsFlow | Root POC |
|------------|-----------|----------|
| Send text | Yes (SPI) | Yes |
| Send template / promo | Yes (basic) | Yes (mature, bulk, onboard) |
| Per-tenant encrypted token | Stored | DB + `.env` fallback |
| Uses tenant token on send | **No** (global env) | Prefer company config |
| Mock provider | Default local | N/A |
| Meta provider | Present | Primary |

---

## 6. Existing webhook implementation

**WhatsFlow:** Persist `WebhookEvent`; update `Message.deliveryStatus` by `waMessageId`.  
**Does not:** create inbound messages, resolve tenant by phone_number_id, verify `X-Hub-Signature-256`, handle interactive replies, update campaign recipients/leads/timeline.

**Root POC:** Inbound text → conversation + auto-reply; status updates; multiple webhook path aliases.

---

## 7. Existing CRM

Customers with `mobileE164`, name, email, opt-in, blacklist, `attributesJson`.  
Conversations with assign + unread.  
No Lead entity, no CustomerTimeline, no FollowUpTask, no customer detail Angular route.

---

## 8. Existing demo

- Enabled in `application-local.yml`
- Seed: **ABC Hospital**, `demo@whatsflow.ai` / `Demo@123`, 500 customers / 20 campaigns / 150 chats
- Catalog fills templates/media/AI/billing/admin
- Scenarios are stubs (no Meta send)
- H2 is **in-memory** → data lost on restart

---

## 9. Existing H2 configuration

`whatsflow/apps/api/src/main/resources/application-local.yml`:

- `jdbc:h2:mem:whatsflow` (PostgreSQL mode)
- Flyway off, `ddl-auto: update`
- H2 console enabled
- Redis excluded

**Gap:** Must move to **file-based** H2 (`./data/whatsflow-demo`) for demo persistence.

---

## 10. Existing PostgreSQL configuration

Default `application.yml` → PostgreSQL + Flyway `validate`.  
**Bug:** `V2__auth_refresh_api_keys.sql` re-creates `refresh_tokens` already in V1 → migrate may fail.  
No `application-uat.yml` / `application-prod.yml` / `application-demo.yml` under WhatsFlow API.

---

## 11. Missing functionality (priority)

1. File-based H2 + `demo` profile  
2. Altitude Labs demo tenant + customer `917506426501` + campaign + `WELCOME20`  
3. `POST /v1/demo/whatsapp/send-promo` (real Meta when configured)  
4. Webhook inbound → Message + Conversation + Lead + Timeline  
5. MessageStatusHistory, CampaignRecipient, PromoCode, Lead, FollowUpTask, CustomerTimeline, OutboxEvent  
6. Campaign send loop + analytics from DB  
7. Angular: CRM detail + timeline + Demo Control Center; inbox must call real send APIs  
8. WebSocket live updates  
9. Tests + Postman + docs listed in master prompt  

---

## 12. Duplicate functionality

- Two WhatsApp stacks (POC vs WhatsFlow) with overlapping `/api/v1/*` paths  
- Demo catalog vs real entities for templates/media/automations  
- Root `dashboard/index.html` vs Angular Live Chat  

**Recommendation:** Keep POC as reference; **port proven Meta flows into WhatsFlow** so one process serves UI + real WhatsApp.

---

## 13. Bugs

- Form publish without tenant check (IDOR)  
- Campaign `RUNNING` does not send  
- Inbox replies unpersisted (frontend-only)  
- Flyway V1/V2 refresh_tokens clash  
- Webhook status update global by `waMessageId` (not tenant-scoped)  

---

## 14. Security issues

- Unsigned Meta webhooks  
- Demo email exposed on public `/v1/demo/status`  
- Local JWT/AES defaults committed (OK for local only; must not ship to prod)  
- RBAC tables unused; every user JWT is `COMPANY_ADMIN`  
- Secrets must stay in `.env` (root POC already uses `DotenvLoader`)  

---

## 15. Recommended changes (incremental)

| Wave | Deliverable |
|------|-------------|
| **W0** | This analysis + implementation plan |
| **W1** | `application-demo.yml` file H2; profiles local/demo/uat/prod skeleton |
| **W2** | Core CRM entities + Flyway V6 (leads, timeline, recipients, promo, status history, tasks, outbox) |
| **W3** | Demo seed → Altitude Labs + WELCOME20 + Harish `917506426501` |
| **W4** | `send-promo` + Meta send using tenant credentials; status stays SENT until webhook |
| **W5** | Webhook inbound + status processors (idempotent) |
| **W6** | Lead automation (Interested → score 85 + HOT_LEAD + task + notification) |
| **W7** | Angular Demo Control Center + customer detail/timeline; wire inbox send |
| **W8** | Tests, Postman, remaining docs, E2E scripts |

---

## Acceptance mapping (today vs target)

| Criterion | Today |
|-----------|-------|
| App runs | Yes (WhatsFlow local + Angular) |
| Demo login | Yes (ABC Hospital seed) |
| H2 persists restart | **No** (mem) |
| Real promo to 7506426501 | **Root POC only**, not WhatsFlow UI |
| Delivered/Read via webhook → CRM | Partial statuses only; no inbound/lead/timeline |
| Tenant isolation | Query-level; incomplete RBAC |
| Secrets not in frontend | Yes |

---

*Next: implement W1–W7 incrementally without breaking existing Demo Login or mock mode.*
