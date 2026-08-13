# 15-minute Altitude Labs demo (WhatsFlow)

## Setup

1. Delete `whatsflow/apps/api/data/` if you need a fresh Altitude Labs seed.
2. Start API: `mvn spring-boot:run "-Dspring-boot.run.profiles=local"`
3. Start web: `npm start` in `whatsflow/apps/web`
4. Login: `demo@whatsflow.ai` / `Demo@123`

## Story

1. Landing → Demo Login  
2. **Demo Control**  
3. SEND DEMO PROMO → `917506426501`  
4. (Mock) SIMULATE CUSTOMER REPLY → `Interested`  
   (Real Meta) customer replies on WhatsApp  
5. Open CRM / Inbox — conversation + HOT_LEAD  
6. Timeline shows SENT → reply → LEAD INTERESTED  
7. Agent replies from Inbox (next: wire POST /messages/text)  
8. Dashboard / Analytics  

## Real Meta

Set `WHATSFLOW_WHATSAPP_PROVIDER=meta` + `WHATSAPP_TOKEN` in `.env`.  
See `docs/WHATSAPP_REAL_DEMO_GUIDE.md`.
