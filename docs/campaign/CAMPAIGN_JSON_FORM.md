# Campaign JSON form — feed DB & run multi-customer

Use one JSON file to define a campaign + many recipients, save it in the database, then launch in one go.

## Sample file

[`forms/altitude-3-customer.campaign.json`](forms/altitude-3-customer.campaign.json)

## JSON shape

```json
{
  "formVersion": "1.0",
  "campaign": {
    "name": "My Campaign",
    "description": "optional",
    "objective": "LEAD_GENERATION",
    "channel": "WHATSAPP",
    "templateName": "altitude_welcome_promo",
    "language": "en",
    "promoCode": "WELCOME20",
    "scheduleType": "IMMEDIATE",
    "approvalRequired": false,
    "templateBodyParameters": ["Name", "WELCOME20"],
    "tracking": { "source": "json-form" }
  },
  "recipients": [
    { "name": "Harish", "mobile": "917506426501", "attributes": { "city": "Mumbai" } },
    { "name": "Amit", "mobile": "917718986249" },
    { "name": "Bharat", "mobile": "917718884343" }
  ],
  "launch": {
    "autoLaunch": false,
    "excludeOptOut": true,
    "excludeBlacklist": true,
    "idempotencyKey": "my-campaign-2026-08-15",
    "sync": false
  }
}
```

---

## Request / response flow

```mermaid
flowchart LR
  A[POST /campaigns/from-form] --> B[(DB: campaigns + customers + audience)]
  B --> C[POST /campaigns/id/validate]
  C --> D[POST /campaigns/id/launch]
  D --> E[Meta send per recipient]
  E --> F[Webhook status + replies]
```

### 0) Login

**Request**
```http
POST /api/v1/auth/login
Content-Type: application/json

{ "email": "demo@whatsflow.ai", "password": "Demo@123" }
```

**Response**
```json
{
  "success": true,
  "data": {
    "accessToken": "<jwt>",
    "tenantId": "<uuid>",
    "email": "demo@whatsflow.ai"
  }
}
```

### 1) Save campaign form into DB (no send yet)

**Request**
```http
POST /api/v1/campaigns/from-form
Authorization: Bearer <jwt>
Content-Type: application/json

{ ...paste JSON form... }
```

**Response**
```json
{
  "success": true,
  "message": "Campaign form saved to database",
  "data": {
    "campaignId": "d73a84a4-....",
    "campaignName": "Altitude Welcome Promo — 3 Customers",
    "status": "DRAFT",
    "templateName": "altitude_welcome_promo",
    "promoCode": "WELCOME20",
    "audienceCount": 3,
    "recipients": [
      { "customerId": "...", "name": "Harish", "mobile": "+917506426501" },
      { "customerId": "...", "name": "Amit", "mobile": "+917718986249" },
      { "customerId": "...", "name": "Bharat", "mobile": "+917718884343" }
    ],
    "next": {
      "validate": "POST /api/v1/campaigns/{id}/validate",
      "launch": "POST /api/v1/campaigns/{id}/launch",
      "launchBody": {
        "customerIds": ["...", "...", "..."],
        "idempotencyKey": "altitude-3-form-v1"
      }
    }
  }
}
```

What is stored:
- `campaigns` row (DRAFT)
- customers upserted by mobile
- `campaign_audiences` row with full form JSON in `filter_json`

### 2) Validate

**Request**
```http
POST /api/v1/campaigns/{campaignId}/validate
Authorization: Bearer <jwt>
```

**Response (example)**
```json
{
  "success": true,
  "data": {
    "valid": true,
    "eligibleCount": 3,
    "errors": [],
    "warnings": []
  }
}
```

### 3) Launch to multiple customers (one go)

**Request**
```http
POST /api/v1/campaigns/{campaignId}/launch
Authorization: Bearer <jwt>
Content-Type: application/json

{
  "customerIds": ["<harish-id>", "<amit-id>", "<bharat-id>"],
  "idempotencyKey": "altitude-3-form-v1",
  "excludeOptOut": true,
  "excludeBlacklist": true
}
```

Or by mobiles:
```json
{
  "mobiles": ["917506426501", "917718986249", "917718884343"],
  "idempotencyKey": "altitude-3-form-v1"
}
```

**Response**
```json
{
  "success": true,
  "message": "Campaign launch queued",
  "data": {
    "executionId": "...",
    "queued": 3,
    "campaignId": "..."
  }
}
```

### 4) Save + run in one call

**Request**
```http
POST /api/v1/campaigns/from-form/run
Authorization: Bearer <jwt>
Content-Type: application/json

{ ...same JSON, set "launch.autoLaunch": true... }
```

**Response** — same as step 1, plus:
```json
{
  "data": {
    "status": "RUNNING",
    "launch": { "executionId": "...", "queued": 3 }
  }
}
```

### 5) Check results

```http
GET /api/v1/campaigns/{id}/recipients
GET /api/v1/campaigns/{id}/analytics
GET /api/v1/conversations
```

---

## curl example (PowerShell)

```powershell
$token = (Invoke-RestMethod http://localhost:8080/api/v1/auth/login -Method POST -ContentType 'application/json' -Body '{"email":"demo@whatsflow.ai","password":"Demo@123"}').data.accessToken
$h = @{ Authorization = "Bearer $token"; 'Content-Type' = 'application/json' }
$form = Get-Content -Raw "docs/campaign/forms/altitude-3-customer.campaign.json"
$created = Invoke-RestMethod http://localhost:8080/api/v1/campaigns/from-form -Method POST -Headers $h -Body $form
$id = $created.data.campaignId
$launchBody = $created.data.next.launchBody | ConvertTo-Json
Invoke-RestMethod "http://localhost:8080/api/v1/campaigns/$id/launch" -Method POST -Headers $h -Body $launchBody
```

## Notes

1. Prefer **from-form** then **launch** (review audience first). Use **from-form/run** only when you intend to send immediately.
2. Use a unique `idempotencyKey` so double-clicks do not duplicate sends.
3. Meta may accept (`SENT`) but not deliver (e.g. error 131049) — that is Meta delivery, not form import.
4. Keep webhook/ngrok up for DELIVERED/READ and replies.
