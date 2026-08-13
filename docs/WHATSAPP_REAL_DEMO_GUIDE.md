# WhatsFlow — Real WhatsApp Demo Guide

## Numbers

| Role | Value |
|------|--------|
| Business | +91 95126 18333 |
| Customer | +91 75064 26501 (`917506426501`) |
| Promo | WELCOME20 |
| Campaign | Altitude Welcome Promo |
| Template | `altitude_welcome_promo` (configurable) |

## Start (Demo / H2 file DB)

```powershell
cd whatsflow/apps/api
# Fresh seed: delete .\data\whatsflow-local (or whatsflow-demo) first
mvn spring-boot:run "-Dspring-boot.run.profiles=local"
```

Web:

```powershell
cd whatsflow/apps/web
npm start
```

Login: `demo@whatsflow.ai` / `Demo@123`

Open: **Demo Control** → http://localhost:4200/app/demo-control

## Mock mode (default)

1. SEND DEMO PROMO → message stored SENT (mock wamid)
2. SIMULATE CUSTOMER REPLY (`Interested`) → inbound message + Lead INTERESTED + score 85 + HOT_LEAD + follow-up
3. Open CRM / Inbox / Timeline

## Real Meta mode

In `.env` (project root or API cwd):

```
WHATSFLOW_WHATSAPP_PROVIDER=meta
WHATSAPP_TOKEN=...
WHATSAPP_PHONE_NUMBER_ID=1226308087231072
WHATSAPP_BUSINESS_ACCOUNT_ID=...
WHATSAPP_VERIFY_TOKEN=AltitudeLabs@2026
WHATSAPP_TEMPLATE_NAME=altitude_welcome_promo
```

Restart API with `local` or `demo` profile.

Webhook (public HTTPS → API):

`GET|POST /api/v1/webhooks/meta/whatsapp`

DELIVERED / READ update **only** from webhooks in Meta mode.

## Important

- Do not run root Altitude POC and WhatsFlow API on port 8080 at the same time.
- File H2 path: `whatsflow/apps/api/data/whatsflow-local` (local) or `whatsflow-demo` (demo profile).
- Analysis: `docs/CURRENT_STATE_ANALYSIS.md`
