# Campaign API

Base: `/api/v1`

## Campaigns
- `POST /campaigns` create
- `POST /campaigns/from-form` import JSON campaign form → DB (customers + campaign + audience)
- `POST /campaigns/from-form/run` import JSON form and launch immediately
- `GET /campaigns` list
- `GET /campaigns/{id}` get
- `PUT /campaigns/{id}` update
- `DELETE /campaigns/{id}` soft delete
- `POST /campaigns/{id}/validate`
- `POST /campaigns/{id}/submit|approve|reject`
- `POST /campaigns/{id}/launch` (async queue + first batch; body may include `customerIds` or `mobiles`)
- `POST /campaigns/{id}/schedule|pause|resume|cancel|duplicate`
- `GET /campaigns/{id}/recipients|customers|messages|events|timeline|analytics`
- `GET /campaigns/analytics/summary|revenue`
- `POST /campaigns/{id}/follow-up|retry-failed|ab-test`
- `POST /campaigns/leads/{leadId}/convert`

See also: [CAMPAIGN_JSON_FORM.md](CAMPAIGN_JSON_FORM.md) and sample [forms/altitude-3-customer.campaign.json](forms/altitude-3-customer.campaign.json).

## Segments
- `GET|POST /segments`
- `POST /segments/{id}/preview`

## Webhooks
- `GET|POST /webhooks/whatsapp` (alias)
- `GET|POST /webhooks/meta/whatsapp`
