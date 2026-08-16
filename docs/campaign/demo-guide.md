# Demo guide

Branch: `feature/relayvo-campaign-platform`

1. `DEMO_MODE=true` + optional `DEMO_CUSTOMER_1/2/3`
2. Start API (local profile) + `npm start` in `whatsflow/apps/web`
3. Login `demo@whatsflow.ai` / `Demo@123`
4. Open Campaigns — summary cards use `/v1/campaigns/analytics/summary`
5. Demo Control Center for promo send / simulate reply when configured

Production: `DEMO_MODE=false` — no demo seed, no automatic demo sends.
