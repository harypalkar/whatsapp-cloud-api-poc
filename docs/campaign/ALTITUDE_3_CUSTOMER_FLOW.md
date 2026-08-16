# Altitude Labs — Campaign flow for test numbers

**Business sender:** `+91 9512618333` (Meta WhatsApp Cloud API)  
**Template:** `altitude_welcome_promo` (approved, language `en`)  
**Promo:** `WELCOME20`  
**Campaign name:** `Altitude Welcome Promo`

## Test audience (fixed)

| # | Name | Mobile (E.164 digits) | Role in demo |
|---|------|------------------------|--------------|
| 1 | Harish | `917506426501` | Customer 1 — YES / Interested journey |
| 2 | Amit | `917718986249` | Customer 2 — “Tell me more” / Information |
| 3 | Bharat | `917718884343` | Customer 3 — NO / Not interested |

Configure in env (do not hardcode in code beyond local defaults):

```bash
DEMO_MODE=true
DEMO_CUSTOMER_1=917506426501
DEMO_CUSTOMER_2=917718986249
DEMO_CUSTOMER_3=917718884343
WHATSFLOW_WHATSAPP_PROVIDER=meta
WHATSAPP_TEMPLATE_NAME=altitude_welcome_promo
```

If **Nilam** is a different person, set her number as `DEMO_CUSTOMER_3` (or add a 4th env) instead of Bharat.

---

## End-to-end campaign flow

```mermaid
flowchart TD
  A[Create / select audience] --> B[Create campaign]
  B --> C[Select template altitude_welcome_promo]
  C --> D[Validate: opt-in, phone, no blacklist, no duplicate]
  D --> E[Preview message + eligible count]
  E --> F[Launch]
  F --> G[Create CampaignRecipient per customer]
  G --> H[Meta Cloud API template send from 9512618333]
  H --> I{Webhook status}
  I -->|delivered| J[Update recipient DELIVERED]
  I -->|read| K[Update recipient READ]
  I -->|failed| L[Store error + optional retry]
  K --> M[Customer reply]
  M --> N{Intent}
  N -->|YES / INTERESTED| O[Tag HOT_LEAD + create Lead]
  N -->|Tell me more| P[Information automation + Lead]
  N -->|NO / STOP| Q[Tag NOT_INTERESTED + exclude later]
  O --> R[Agent / conversion / revenue]
  P --> R
  Q --> S[Analytics only]
  R --> T[Campaign analytics from DB]
```

---

## Step-by-step (ops)

### 1. Audience
Ensure each number exists as a CRM customer:

- `optedIn = true`
- `blacklisted = false`
- valid WhatsApp mobile

| Customer | Create / find |
|----------|----------------|
| Harish | `+917506426501` |
| Amit | `+917718986249` |
| Bharat | `+917718884343` |

### 2. Campaign
- Name: `Altitude Welcome Promo`
- Channel: WhatsApp
- Sender: phone number id for `9512618333`
- Template: `altitude_welcome_promo`
- Variables: `{{1}}` = customer name, `{{2}}` = `WELCOME20`
- Schedule: Immediate (for demo) or Scheduled

### 3. Validation (must pass before launch)

| Check | Expected for these 3 |
|-------|----------------------|
| Audience size | 3 |
| Valid phones | 3 |
| Duplicates | 0 |
| Opted out | 0 |
| Blacklisted | 0 |
| Eligible | **3** |

### 4. Launch
- Create one `CampaignExecution`
- Create 3 `CampaignRecipient` rows (`QUEUED` → `SENT`)
- Call Meta **once per recipient** (do not spam the same number repeatedly)
- Store `wa_message_id` (`wamid`)

**APIs (Relayvo backend):**

```http
POST /api/v1/campaigns
POST /api/v1/campaigns/{id}/validate
POST /api/v1/campaigns/{id}/preview
POST /api/v1/campaigns/{id}/launch
  { "customerIds": ["…harish…","…amit…","…bharat…"], "idempotencyKey": "altitude-3-YYYYMMDD" }
```

Demo one-shot (single number):

```http
POST /api/v1/demo/whatsapp/send-promo
{ "mobile": "917506426501" }
```

### 5. Delivery / read (Meta → webhook)
Configure Meta callback to:

`https://<public-host>/api/v1/webhooks/whatsapp`

Statuses: `sent` → `delivered` → `read` (or `failed`)

Without a public webhook, the app only knows **SENT (accepted by Meta)**, not phone delivery.

### 6. Reply journeys (per number)

| Customer | Reply | Automation |
|----------|-------|------------|
| Harish `7506426501` | `YES` | Tag `PROMO_INTERESTED` / `HOT_LEAD` → Lead → Agent → Conversion |
| Amit `7718986249` | `Tell me more` | Intent `INFORMATION` → Lead / follow-up |
| Bharat `7718884343` | `NO` | Intent `NOT_INTERESTED` → tag → exclude from future campaigns |

Simulate without Meta:

```http
POST /api/v1/demo/whatsapp/simulate-reply
{ "mobile": "917506426501", "text": "YES" }
```

### 7. Analytics (from DB only)
After send + webhooks + replies:

- Sent / Delivered / Read / Failed  
- Replies / Leads / Conversions / Revenue / ROI  

```http
GET /api/v1/campaigns/{id}/analytics
GET /api/v1/campaigns/{id}/recipients
```

---

## Rules for these numbers

1. **Only marketing templates** for cold send (no free-text promo).
2. **One launch per campaign execution** — avoid many resends to Harish (Meta may accept but not deliver).
3. Use **idempotencyKey** so double-click does not duplicate sends.
4. Keep POC WhatsApp app and Relayvo backend **separate**; Relayvo uses its own Meta env.
5. Relayvo UI (`Releyvo` on :4200) is separate from messaging; messaging is API/Meta.

---

## Quick runbook checklist

- [ ] Env: Meta token + phone number id for `9512618333`
- [ ] `DEMO_CUSTOMER_1/2/3` set to the three mobiles above
- [ ] Customers opted-in in DB
- [ ] Template `altitude_welcome_promo` APPROVED (`en`)
- [ ] Validate → Preview → Launch (3 eligible)
- [ ] Webhook public URL configured
- [ ] Each phone checks chat with **+91 95126 18333**
- [ ] Replies drive YES / INFO / NO journeys
- [ ] Analytics show DB counts (not hardcoded)
