# Existing RELAYVO Campaign Analysis

**Date:** 2026-08-17 (updated after Path B flow engine)  
**Scope:** WhatsFlow API (`whatsflow/apps/api`) + Releyvo UI (`../Releyvo`)  
**Rule:** Extend existing stack — no duplicate campaign system.

---

## Executive verdict

| Question | Answer |
|----------|--------|
| Does RELAYVO have a **template blast** (template → customers → webhook → CRM)? | **YES** — `CampaignOrchestrator` / `CampaignExecutionService` |
| Does RELAYVO have an **interactive JSON node flow engine**? | **YES** — `CampaignFlowEngine` + `campaign_versions` / `campaign_states` |
| Altitude Higher Level flow (Strength / Energy / Focus / Overall)? | **YES** — `docs/campaign/forms/altitude-higher-level.flow.json` |
| End-to-end runnable today? | **YES** in MOCK; **YES** in META with `confirmReal` + webhook |

---

## 1. Existing campaign flow (two paths)

### A. Template blast (original)

```
Create → Validate → Launch → batch send template → webhook status → keyword CRM
```

Services: `CampaignOrchestrator`, `CampaignExecutionService`, `CampaignScheduler`

### B. JSON node flow (Path B — added)

```
Campaign JSON → campaign_versions.flow_json
        ↓
Validate → Publish → Start (execution + recipients + states **QUEUED**)
        ↓
CampaignScheduler.processQueuedFlowCampaigns → processQueuedFlowStates
        ↓
CampaignFlowEngine.executeNode (per customer)
        ↓
WhatsAppProvider (mock | meta)
        ↓
Webhook inbound → handleInboundReply → option.nextNode
        ↓
CRM timeline + campaign_events + analytics
```

**Engine:** `CampaignFlowEngine.java` — generic `option.nextNode` transitions (no hard-coded Strength/Energy in Java).

---

## 2. Database tables

| Table | Purpose |
|-------|---------|
| `campaigns` | Campaign header, status lifecycle |
| `campaign_versions` | Versioned `flow_json` (source of truth) |
| `campaign_states` | Per-customer `current_node_id`, interest, productInterest |
| `campaign_recipients` | Audience + send status |
| `campaign_executions` | Start runs, idempotency |
| `campaign_events` | MESSAGE_SENT, OPTION_SELECTED, COMPLETED, … |
| `webhook_provider_events` | Idempotency (`provider_event_id` unique) |
| `customers`, `conversations`, `messages` | CRM + messaging |
| `customer_timeline_events` | Campaign Started, Option Selected, … |
| `webhook_events` | Raw webhook audit |

Migrations: `V7` platform core, `V10` flow runtime, `V11` CLOB wideners.

---

## 3. APIs

Base: `http://localhost:8080/api`

| Area | Endpoints |
|------|-----------|
| Auth | `POST /v1/auth/login` |
| Campaign CRUD | `/v1/campaigns` |
| **Flow** | `/v1/campaigns/{id}/flow`, `/flow/validate`, `/flow/publish`, `/flow/start`, `/flow/states`, `/flow/analytics`, `/flow/simulate-reply` |
| Blast | `/v1/campaigns/{id}/launch`, `/schedule`, `/pause`, `/resume` |
| Import | `POST /v1/campaigns/from-form`, `/from-form/run` |
| Webhook | `GET|POST /v1/webhooks/whatsapp` |
| Customers | `/v1/customers`, `/v1/customers/{id}/timeline` |

Postman: `postman/RELAYVO_CAMPAIGN_FLOW.postman_collection.json`

---

## 4. Frontend

| UI | URL | Campaign features |
|----|-----|-------------------|
| **Releyvo** (primary) | `http://localhost:4200` | Campaigns list, Campaign detail (flow map, JSON, validate, publish, start, simulate) |
| WhatsFlow Angular | `http://localhost:4300` | Legacy campaigns page |
| Demo Control | Releyvo → Demo Control | START REAL FLOW, simulate replies |

Key files:
- `Releyvo/app/components/live-lists.tsx`
- `Releyvo/app/components/campaign-detail.tsx`
- `Releyvo/app/components/demo-control.tsx`
- `Releyvo/app/lib/api.ts`

---

## 5. WhatsApp integration

| Mode | Config | Provider |
|------|--------|----------|
| MOCK | `WHATSFLOW_WHATSAPP_PROVIDER=mock` | `MockWhatsAppProvider` |
| META | `WHATSFLOW_WHATSAPP_PROVIDER=meta` | `MetaCloudProvider` |

Env vars (never in source): `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_BUSINESS_ACCOUNT_ID`, `WHATSAPP_VERIFY_TOKEN`

Business sender: `+91 9512618333` (template `altitude_welcome_promo`)

---

## 6. Campaign JSON location

| File | Role |
|------|------|
| `docs/campaign/forms/altitude-higher-level.flow.json` | Full node graph (canonical content) |
| `docs/campaign/forms/altitude-higher-level.campaign.json` | Importable form v2.0 (template entry for Meta) |
| DB `campaign_versions.flow_json` | **Runtime source of truth** after save/publish |

---

## 7. Altitude flow branches

```
ENTRY → Strength → Mountain Forge → CTA → END
      → Energy   → Mountain Blood → CTA → END
      → Focus    → Boardroom Black → Coffee/Chocolate/Compare → CTA → END
      → Overall  → Collection → product sub-flows
```

---

## 8. Tests

| Test | Profile | Coverage |
|------|---------|----------|
| `AltitudeCampaignFlowE2ETest` | `test` | Mini inline flow, 3 paths |
| `AltitudeCampaignE2ETest` | `test` | Full classpath JSON, multi-step replies |
| `CampaignCamSuiteIT` | `test` | 45 blast-path tests |

---

## 9. Files modified for flow runtime (key)

**Backend**
- `campaign/service/CampaignFlowEngine.java`
- `campaign/api/CampaignController.java`
- `webhook/service/WebhookService.java`
- `whatsapp/provider/MetaCloudProvider.java`, `MockWhatsAppProvider.java`
- `demo/service/DemoSeedService.java`
- `db/migration/V10__campaign_flow_runtime.sql`

**Frontend (Releyvo)**
- `app/components/campaign-detail.tsx` (new)
- `app/components/live-lists.tsx`
- `app/components/demo-control.tsx`
- `app/relayvo-app.tsx`
- `app/lib/api.ts`

**Docs / Postman**
- `docs/EXISTING_CAMPAIGN_ANALYSIS.md` (this file)
- `docs/CAMPAIGN_CURRENT_STATUS.md`
- `postman/RELAYVO_CAMPAIGN_FLOW.postman_collection.json`

---

## 10. Remaining gaps

- Visual graph editor (not a drag-drop builder; node list + JSON viewer)
- LIST messages for 4+ options in one interactive message
- Full Focus “Compare Both” branch manual QA on real Meta
- WhatsFlow Angular campaign page not fully wired to flow APIs
