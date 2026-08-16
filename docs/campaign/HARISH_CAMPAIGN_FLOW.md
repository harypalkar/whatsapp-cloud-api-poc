# Harish campaign — defined flow

**Campaign:** `Harish Altitude Welcome`  
**Customer:** Harish · `917506426501`  
**Business sender:** `+91 9512618333`  
**Template:** `altitude_welcome_promo` (`en`)  
**Promo:** `WELCOME20`

## Defined journey

```mermaid
flowchart TD
  A[Create campaign: Harish Altitude Welcome] --> B[Audience: Harish only]
  B --> C[Send template altitude_welcome_promo]
  C --> D[Meta accepts → SENT + wamid]
  D --> E[Webhook: delivered / read]
  E --> F[Harish replies YES on phone]
  F --> G[Webhook inbound → Inbox]
  G --> H[Intent YES → HOT_LEAD + Lead + Follow-up task]
  H --> I[Agent / conversion in CRM]
```

## Steps (ops)

| Step | Action | Where |
|------|--------|--------|
| 1 | Keep API `:8080` + ngrok running | Terminal |
| 2 | Meta webhook = `https://<ngrok>/webhook/whatsapp` | Meta Developers |
| 3 | Create / open campaign | Releyvo **Demo Control** or API |
| 4 | **SEND DEMO PROMO** to Harish | http://localhost:4200 → Demo Control |
| 5 | Harish opens WhatsApp chat with **9512618333** | Phone |
| 6 | Reply **`YES`** (not Simulate) | Phone |
| 7 | See thread in **Team inbox** | http://localhost:4200 → Team inbox |
| 8 | Timeline shows HOT_LEAD / lead | Demo Control |

## Reply automation (Harish)

| Reply | Result |
|-------|--------|
| `YES` / `Interested` | Tag `HOT_LEAD`, Lead status `INTERESTED`, follow-up task |
| Other text | Stored in Inbox only (no lead automation) |

## APIs

```http
POST /api/v1/campaigns
{
  "name": "Harish Altitude Welcome",
  "templateName": "altitude_welcome_promo",
  "language": "en",
  "promoCode": "WELCOME20",
  "channel": "WHATSAPP",
  "scheduleType": "IMMEDIATE",
  "audienceCustomerIds": ["<harish-customer-uuid>"]
}

POST /api/v1/demo/whatsapp/send-promo
{ "mobile": "917506426501" }
```

## UI

- **Releyvo:** http://localhost:4200 → **Demo Control** → select Harish → SEND DEMO PROMO → **Team inbox**
- **Demo Console:** http://localhost:4300/app/demo-control (same backend)

## Rules

1. One promo send per test window — avoid spam-resending Harish.
2. Ngrok must be up or replies never reach Inbox.
3. Template language must be `en`.
