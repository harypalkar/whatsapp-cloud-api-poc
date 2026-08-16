# Live Localtunnel webhook (auto-started)

Tool: [Localtunnel](https://theboroer.github.io/localtunnel-www/)

Public URL: https://relayvo-whatsapp-demo.loca.lt

## Meta WhatsApp → Configuration → Webhook

- **Callback URL:** https://relayvo-whatsapp-demo.loca.lt/api/v1/webhooks/whatsapp
- **Verify token:** AltitudeLabs@2026  (must match WHATSAPP_VERIFY_TOKEN in .env)
- Subscribe field: **messages**

Alternate path (also works):
- https://relayvo-whatsapp-demo.loca.lt/api/v1/webhooks/meta/whatsapp

## Keep running

Leave the localtunnel process running while testing Harish replies.
API must stay on localhost:8080.

## Harish real test

1. Promo already sent from +91 9512618333 → 917506426501
2. Set webhook URL above in Meta and click Verify
3. On Harish phone reply: YES
4. Check Demo Control / Inbox on http://localhost:4300
