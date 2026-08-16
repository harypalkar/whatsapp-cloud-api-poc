# Relayvo — thin WhatsApp test module

This module lives **inside Relayvo_Backend only**.

It does **not** merge or call the separate WhatsApp Cloud API POC app.

## What it uses
- Relayvo `WhatsAppProvider` SPI (`mock` | `meta`)
- Env-based credentials (never hardcoded)

## Enable
```bash
# safe local mock
whatsapp.provider=mock
whatsflow.whatsapp-test.enabled=true

# or demo mode
DEMO_MODE=true

# real Meta (manual)
WHATSFLOW_WHATSAPP_PROVIDER=meta
WHATSAPP_PHONE_NUMBER_ID=...
WHATSAPP_BUSINESS_ACCOUNT_ID=...
WHATSAPP_TOKEN=...
WHATSAPP_API_VERSION=v23.0
WHATSAPP_VERIFY_TOKEN=...
whatsflow.whatsapp-test.enabled=true
```

## APIs (JWT required except webhooks)
- `GET  /api/v1/whatsapp/test/status`
- `POST /api/v1/whatsapp/test/send-template`
- `POST /api/v1/whatsapp/test/send-text`

### Example template body
```json
{
  "toMobile": "917506426501",
  "templateName": "your_approved_template",
  "language": "en",
  "bodyParams": ["Customer", "PROMO"]
}
```

## Webhooks (already in Relayvo)
- `GET|POST /api/v1/webhooks/whatsapp`
- `GET|POST /api/v1/webhooks/meta/whatsapp`

## Safety
- Tokens never logged or returned
- In `DEMO_MODE`, sends are restricted to `DEMO_CUSTOMER_1/2/3`
- Production should keep `whatsflow.whatsapp-test.enabled=false` unless intentionally testing
- Respect Meta template / opt-in / rate limits

## POC relationship
| App | Role |
|-----|------|
| WhatsApp POC | Standalone proven Meta sandbox — leave untouched |
| Relayvo_Backend | Product API + this thin test module |
| Releyvo (Next.js) | Frontend — call Relayvo APIs only |
