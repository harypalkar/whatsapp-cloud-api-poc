# How to test the Altitude campaign from the frontend

There are **two frontends**. Do not mix them.

| Frontend | URL | What it is |
|----------|-----|------------|
| **Relayvo UI** (`Releyvo`) | http://localhost:4200 | Product UI (Campaigns screen exists; **not yet wired to live Meta API**) |
| **WhatsFlow Demo Console** | http://localhost:4300 (recommended) | Working Demo Control that **can send real Meta campaigns** |

Backend (required for real sends): http://localhost:8080/api

---

## A) Walk the campaign flow in Relayvo UI (visual)

Use this to show / click through the product screens.

1. Open **http://localhost:4200**
2. Stay in **User UI** (organization workspace)
3. Sidebar → **Campaigns**
4. Review the campaigns table and guardrails notice (opt-out / frequency)
5. Click **Create campaign** (opens draft UX in the UI system)
6. Also open:
   - **Contacts** — audience
   - **Message templates** — template catalogue
   - **Team inbox** — where replies would appear
   - **Analytics** — funnel / performance views

> This UI is currently a **high-fidelity reference** (sample data). It does **not** yet call Relayvo_Backend to send WhatsApp. Real Meta send = section B or C.

---

## B) Real Meta campaign test from Demo Console (recommended today)

Keeps Relayvo UI on **4200**. Run WhatsFlow web on **4300** only for live send testing.

### 1. Start services

```text
Backend (already):  localhost:8080   WHATSFLOW_WHATSAPP_PROVIDER=meta
Relayvo UI:         localhost:4200   (Releyvo Next.js)
Demo Console:       localhost:4300   (WhatsFlow Angular — optional second terminal)
```

```powershell
cd whatsflow\apps\web
npx ng serve --port 4300
```

### 2. Login

Open http://localhost:4300  

- Email: `demo@whatsflow.ai`  
- Password: `Demo@123`  
- Use **Demo Login** if shown  

### 3. Open Demo Control

Sidebar → **Demo Control** (`/app/demo-control`)

You should see:

- Company: Altitude Labs  
- Business number: +91 95126 18333  
- Primary customer: 917506426501  
- Campaign: Altitude Welcome Promo  
- Promo: WELCOME20  
- Provider: **meta** / REAL  

### 4. Send campaign message (per number)

| Customer | Mobile | Action |
|----------|--------|--------|
| Harish | 917506426501 | Send promo (or set mobile then send) |
| Amit | 917718986249 | Send promo to this mobile |
| Bharat | 917718884343 | Send promo to this mobile |

Flow on screen:

1. Confirm provider = **meta**  
2. Enter / select customer mobile  
3. Click **Send promo** / Send WhatsApp  
4. UI should show **SENT** + Meta message id (`wamid…`)  
5. Check WhatsApp on that phone → chat with **+91 95126 18333**

### 5. Simulate reply journeys (if Meta reply not available)

| Customer | Simulate text | Expected |
|----------|---------------|----------|
| Harish | `YES` | Lead / HOT_LEAD |
| Amit | `Tell me more` | Information automation |
| Bharat | `NO` | NOT_INTERESTED |

Use **Simulate reply** on Demo Control, then open **Inbox** / customer timeline.

### 6. Check results in UI

- **Campaigns** — campaign status / counts (when wired to analytics API)  
- **Inbox** — conversation after reply  
- **Demo Control** — timeline events  

---

## C) Frontend test path (target — when Relayvo Campaigns is API-wired)

This is the flow you will use from **http://localhost:4200** once Campaigns calls Relayvo_Backend:

```text
Login (Relayvo)
   → Campaigns
   → Create campaign “Altitude Welcome Promo”
   → Select WhatsApp sender (+91 9512618333)
   → Select template altitude_welcome_promo
   → Select audience: Harish, Amit, Bharat (3 numbers)
   → Validate (Eligible = 3)
   → Preview
   → Launch
   → Recipients show SENT / DELIVERED / READ
   → Inbox shows replies
   → Analytics shows DB metrics
```

Until that wiring exists, use **section B** for real Meta tests and **section A** for UI demos.

---

## Checklist before any frontend Meta test

- [ ] API up on `:8080` with `meta` provider  
- [ ] `.env` has token + phone number id for 9512618333  
- [ ] Template `altitude_welcome_promo` APPROVED (`en`)  
- [ ] Avoid many resends to the same number (esp. Harish)  
- [ ] Phone checks Business chat / message requests  
- [ ] Public webhook (for DELIVERED/READ) if you need delivery status in UI  

---

## Numbers under test

| Name | Number |
|------|--------|
| Harish | 917506426501 |
| Amit | 917718986249 |
| Bharat | 917718884343 |
