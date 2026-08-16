# Campaign Platform (RELAYVO / WhatsFlow)

Extends the existing WhatsFlow SaaS app — not a separate demo.

## Architecture

\\\mermaid
flowchart TB
  User --> Angular
  Angular --> API[Spring Boot /api]
  API --> CampaignModule
  CampaignModule --> Execution[CampaignExecutionService]
  Execution --> WA[WhatsAppProvider SPI]
  WA --> Meta[Meta Cloud API]
  Meta --> Customer
  Meta --> Webhook[/v1/webhooks/whatsapp]
  Webhook --> Message
  Message --> Conversation
  Message --> Automation
  Automation --> Lead
  Lead --> Conversion
  Conversion --> Analytics
\\\

## Key env

- DEMO_MODE / DEMO_CUSTOMER_1 / DEMO_CUSTOMER_2 / DEMO_CUSTOMER_3
- WHATSAPP_PHONE_NUMBER_ID, WHATSAPP_BUSINESS_ACCOUNT_ID, WHATSAPP_TOKEN, WHATSAPP_API_VERSION, WHATSAPP_VERIFY_TOKEN
- WHATSFLOW_WHATSAPP_PROVIDER=mock|meta

## APIs

See [api.md](api.md) · DB [database.md](database.md) · Testing [testing.md](testing.md) · Meta [meta-whatsapp.md](meta-whatsapp.md)
