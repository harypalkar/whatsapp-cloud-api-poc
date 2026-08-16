# Altitude Higher Level — interactive flow

Node graph for Path B. Source of truth:

- Flow only: [`altitude-higher-level.flow.json`](forms/altitude-higher-level.flow.json)
- Importable form (campaign + recipients + flow): [`altitude-higher-level.campaign.json`](forms/altitude-higher-level.campaign.json)

## Branches

| Reply | Interest | Product tag | Next product node |
|-------|----------|-------------|-------------------|
| Strength | STRENGTH | MOUNTAIN_FORGE | STRENGTH_001 |
| Energy | ENERGY | MOUNTAIN_BLOOD | ENERGY_001 |
| Focus | FOCUS | BOARDROOM_BLACK | FOCUS_001 |
| Overall Performance | OVERALL | ALTITUDE_COLLECTION | OVERALL_001 |

Meta reply buttons are limited to **3**; the entry question is sent as text and matching accepts typed titles (including Overall).

## Run (mock first)

```http
POST /api/v1/campaigns/from-form
Authorization: Bearer …
Content-Type: application/json

<altitude-higher-level.campaign.json>

POST /api/v1/campaigns/{id}/flow/publish
POST /api/v1/campaigns/{id}/flow/start
{ "customerIds": ["…"], "idempotencyKey": "hl-1", "confirmReal": false }

POST /api/v1/campaigns/{id}/flow/simulate-reply
{ "customerId": "…", "text": "Strength" }
```

Or set `"launch": { "autoLaunch": true, … }` and call `POST /api/v1/campaigns/from-form/run`.

See also [`../CAMPAIGN_CURRENT_STATUS.md`](../CAMPAIGN_CURRENT_STATUS.md).
