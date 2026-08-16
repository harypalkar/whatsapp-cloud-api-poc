# Meta WhatsApp manual test

1. Set env (never commit secrets):
   - `WHATSFLOW_WHATSAPP_PROVIDER=meta`
   - `WHATSAPP_PHONE_NUMBER_ID`
   - `WHATSAPP_BUSINESS_ACCOUNT_ID`
   - `WHATSAPP_TOKEN`
   - `WHATSAPP_API_VERSION`
   - `WHATSAPP_VERIFY_TOKEN`
   - `WHATSAPP_TEMPLATE_NAME` (approved template)
2. Start API: `mvn spring-boot:run "-Dspring-boot.run.profiles=local"`
3. Expose webhook: `https://<host>/api/v1/webhooks/whatsapp`
4. Verify GET challenge in Meta Developer Console.
5. Create campaign → validate → launch with opted-in test customers (`DEMO_CUSTOMER_*` only when `DEMO_MODE=true`).
6. Confirm Meta message ID stored on `campaign_recipients.wa_message_id`.
7. Reply from phone → inbound message + automation + lead.
8. Check `/v1/campaigns/{id}/analytics` — numbers from DB only.

Respect opt-in, templates, and Meta rate/quality limits.
