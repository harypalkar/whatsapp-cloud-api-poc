# Campaign current status (Path B — node flow engine)

**Date:** 2026-08-17  
**Decision:** Path B — extend the existing platform with a generic JSON node flow engine (no duplicate campaign system).

## Runtime status

| Check | Status |
|-------|--------|
| Backend compiles | OK |
| `AltitudeCampaignFlowE2ETest` | **PASS** (mock, inline mini-flow) |
| `AltitudeCampaignE2ETest` | **PASS** (full classpath JSON: Strength / Energy / Focus branches) |
| Releyvo campaign list → detail | Wired (`live-lists.tsx` → `campaign-detail.tsx`) |
| Postman collection | `postman/RELAYVO_CAMPAIGN_FLOW.postman_collection.json` |
| Postman environment | `postman/RELAYVO_LOCAL.postman_environment.json` |

## What exists now

| Piece | Status |
|--------|--------|
| Flyway `V10__campaign_flow_runtime.sql` | `campaign_versions`, `campaign_states`, `webhook_provider_events` |
| `CampaignFlowEngine` | validate / save / publish / **queue start** / worker `processQueuedFlowStates` / inbound reply / simulate / analytics / pause gate / resume from `currentNodeId` |
| Interactive buttons + list | `sendInteractiveButtons` + `sendInteractiveList` when LIST or >3 options |
| `CampaignScheduler` flow worker | `processQueuedFlowCampaigns()` every 10s |
| `campaign_states.selected_at` | V12 migration + `LocalSchemaPatcher` |
| Webhook resume | inbound replies → flow engine (idempotent via `provider_event_id`) |
| APIs `/v1/campaigns/{id}/flow*` | Done |
| Form import `flow` (formVersion 2.0) | `POST /v1/campaigns/from-form` |
| Altitude Higher Level JSON | `docs/campaign/forms/altitude-higher-level.flow.json` |
| Altitude import form | `docs/campaign/forms/altitude-higher-level.campaign.json` |
| 3-customer demo | `application-local.yml` + `DemoSeedService` (Harish / Amit / Bharat) |
| Template blast (YES/INFO/NO) | Unchanged — launch / from-form 1.0 |

## Flow APIs

```
POST   /api/v1/campaigns/{id}/flow
GET    /api/v1/campaigns/{id}/flow
POST   /api/v1/campaigns/{id}/flow/validate
POST   /api/v1/campaigns/{id}/flow/publish
POST   /api/v1/campaigns/{id}/flow/start        # { customerIds[], idempotencyKey, confirmReal }
GET    /api/v1/campaigns/{id}/flow/states
GET    /api/v1/campaigns/{id}/flow/analytics
POST   /api/v1/campaigns/{id}/flow/simulate-reply  # { customerId, text }
```

**Real Meta start** requires `"confirmReal": true`. Use `WHATSFLOW_WHATSAPP_PROVIDER=mock` for local/MOCK tests.

## Start commands

**Backend (mock):**
```powershell
cd whatsflow/apps/api
$env:WHATSFLOW_WHATSAPP_PROVIDER='mock'
$env:DEMO_MODE='true'
mvn spring-boot:run "-Dspring-boot.run.profiles=local" "-DskipTests"
```

**Releyvo UI:**
```powershell
cd ..\..\Releyvo
npx next dev -p 4200
```

**H2 E2E tests:**
```powershell
cd whatsflow/apps/api
mvn test "-Dtest=AltitudeCampaignE2ETest,AltitudeCampaignFlowE2ETest"
```

## MOCK demo steps (3 customers)

1. Login Releyvo → `demo@whatsflow.ai` / `Demo@123`
2. **Campaigns** → click a campaign → **Validate** → **Publish**
3. **Start TEST CAMPAIGN** (3 customers) or **Demo Control → START REAL FLOW**
4. Simulate replies:
   - Harish: `Strength` → `Discover Forge`
   - Amit: `Energy` → `Discover Blood`
   - Bharat: `Focus` → `Coffee` → `Choose Coffee` (FOCUS_RITUAL path)
5. Verify **Flow analytics**, **States**, CRM timeline

## REAL Meta steps

1. Set env:
```powershell
$env:WHATSAPP_PROVIDER_MODE='META'
$env:WHATSFLOW_WHATSAPP_PROVIDER='meta'
$env:WHATSAPP_ACCESS_TOKEN='...'   # or WHATSAPP_TOKEN
$env:WHATSAPP_PHONE_NUMBER_ID='...'
$env:DEMO_MODE='true'
```
2. Tunnel: `npx localtunnel --port 8080 --subdomain relayvo-whatsapp-demo`
   → Meta callback: `https://relayvo-whatsapp-demo.loca.lt/webhook/whatsapp` (rewrites to `/api/v1/webhooks/whatsapp`)
3. Verify token: `AltitudeLabs@2026`
4. Releyvo → **Demo Control** → **START REAL FLOW** → confirm dialog → **SEND TEST CAMPAIGN** (`confirmReal: true`)
5. **Do not use simulate-reply** — customers reply on phones: YES → Strength/Energy/Focus buttons
6. Harish: YES → Strength → Discover Forge | Amit: YES → Energy → Discover Blood | Bharat: YES → Focus → Coffee → ritual

## DB verification queries (H2 console `http://localhost:8080/api/h2-console`)

```sql
SELECT id, name, status FROM campaigns WHERE name LIKE '%Higher Level%';
SELECT id, campaign_id, version_no, status FROM campaign_versions ORDER BY created_date DESC;
SELECT campaign_id, customer_id, status, wa_message_id FROM campaign_recipients;
SELECT campaign_id, customer_id, current_node_id, state, interest, product_interest, selected_at FROM campaign_states;
SELECT id, campaign_id, status, started_at FROM campaign_executions ORDER BY started_at DESC;
SELECT campaign_id, event_type, event_time FROM campaign_events ORDER BY event_time DESC;
SELECT customer_id, direction, type, delivery_status FROM messages WHERE campaign_id IS NOT NULL;
SELECT id, name, mobile_e164, attributes_json FROM customers;
SELECT customer_id, event_type, event_description FROM customer_timeline_events ORDER BY created_date DESC;
SELECT provider_event_id, event_type FROM webhook_provider_events ORDER BY created_date DESC;
```

## Known follow-ups

- Full visual graph editor (node map is list + JSON viewer today)
- Avoid Meta spam limits (error 131049)
- Delivered/read webhook → recipient status (partially wired via blast path)
