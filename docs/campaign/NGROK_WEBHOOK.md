# ngrok webhook for Altitude Labs (Meta → local backend)

## One-time ngrok auth

```powershell
ngrok config add-authtoken <your-token-from-ngrok-dashboard>
```

Rotate the token in the ngrok dashboard if it was shared in chat.

## Start stack (3 terminals)

**Terminal 1 — backend**

```powershell
.\scripts\start-backend-meta.ps1
```

Ensure `.env` in repo root has a **fresh** Meta token:

```env
WHATSAPP_TOKEN=EAA...new_token_from_meta_console
WHATSAPP_PHONE_NUMBER_ID=1226308087231072
WHATSAPP_VERIFY_TOKEN=AltitudeLabs@2026
WHATSFLOW_WHATSAPP_PROVIDER=meta
DEMO_MODE=true
```

**Terminal 2 — ngrok**

```powershell
.\scripts\start-webhook-ngrok.ps1
```

Copy the `https://....ngrok-free.dev` host from the ngrok window.

**Terminal 3 — frontend**

```powershell
cd ..\Releyvo
npm run dev
```

Open **http://127.0.0.1:4200**

## Meta → WhatsApp → Configuration → Webhook

| Field | Value |
|--------|--------|
| **Callback URL** | `https://<your-ngrok-host>/webhook/whatsapp` |
| **Verify token** | `AltitudeLabs@2026` |

Example (replace with your current ngrok host):

`https://overreach-wired-copper.ngrok-free.dev/webhook/whatsapp`

Subscribe to **messages**.

The app rewrites `/webhook/whatsapp` → `/api/v1/webhooks/whatsapp` automatically.

## Meta test recipient

Developer Console → WhatsApp → **API Setup** → **To** → add **+91 7506426501** and complete OTP.

## Verify everything

```powershell
.\scripts\test-altitude-setup.ps1 -NgrokWebhookBase "https://overreach-wired-copper.ngrok-free.dev"
.\scripts\test-altitude-setup.ps1 -NgrokWebhookBase "https://overreach-wired-copper.ngrok-free.dev" -SendTest
```

## Test full Altitude flow

1. Campaigns → **Altitude Higher Level** → **Start campaign (3 customers, REAL)** → **SEND**
2. Phone receives template → Welcome → **Strength / Energy / Focus**
3. Tap **Strength** → Mountain Forge → **Discover Forge** → product link  
   (button taps require ngrok + backend running)

## Troubleshooting

| Symptom | Fix |
|---------|-----|
| Meta verify fails | Token must be exactly `AltitudeLabs@2026` in `.env` and Meta |
| Send 401 | New `WHATSAPP_TOKEN` in `.env`, restart backend |
| Buttons do nothing | ngrok terminal must stay open; webhook URL must match current ngrok host |
| Free ngrok URL changed | Update Meta callback URL after each ngrok restart |
