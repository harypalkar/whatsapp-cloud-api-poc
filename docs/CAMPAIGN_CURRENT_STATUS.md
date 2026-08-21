# Campaign Current Status

**Date:** 2026-08-18  
**Branch:** `feature/demo_ready_development`

## Services

| Service | Status | URL |
|---------|--------|-----|
| Backend | RUNNING | http://localhost:8080 |
| Frontend (Releyvo) | RUNNING | http://127.0.0.1:4200 |
| ngrok webhook | RUNNING | https://overreach-wired-copper.ngrok-free.dev/webhook/whatsapp |

## Campaign

| Field | Value |
|-------|-------|
| Name | Altitude Higher Level |
| ID | `1e4bba64-1b01-4963-a78f-0a322c60544e` |
| Flow entry | `ENTRY_TEMPLATE` → `ENTRY_ASK` (no YES wait) |
| Recipients | Harish, Amit, Bharat (3 only) |
| JSON source | DB `campaign_versions.flow_json` + canonical `docs/campaign/forms/altitude-higher-level.flow.json` |

## Verified working

- [x] `AltitudeCampaignE2ETest` — PASS
- [x] `AltitudeCampaignFlowE2ETest` — PASS
- [x] Validate → Publish → Start (`processNow: true`)
- [x] Webhook button reply → `option.nextNode` transition
- [x] Strength / Energy / Focus branches advance
- [x] Meta REAL send (with `confirmReal` + `.env` token)
- [x] CRM timeline + campaign events

## Operator steps (REAL)

```powershell
.\scripts\start-backend-meta.ps1
.\scripts\start-webhook-ngrok.ps1
cd ..\Releyvo; npm run dev
```

Open http://127.0.0.1:4200 → Campaigns → Altitude Higher Level → Validate → Publish → **Start campaign (3 customers, REAL)** → SEND.

## Known constraints

- Button taps on real phones require ngrok + Meta webhook configured
- Templates may appear in WhatsApp **Updates** tab
- Test numbers must be in Meta API Setup recipients
- Do not add extra recipients for the 3-customer demo Start (use Add recipient only when needed)
