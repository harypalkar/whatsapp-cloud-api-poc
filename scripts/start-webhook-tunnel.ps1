# Expose local WhatsFlow API webhook to Meta via localtunnel (fixed subdomain).
# Run in a separate terminal while backend is on http://localhost:8080
# Meta callback: https://relayvo-whatsapp-demo.loca.lt/api/v1/webhooks/whatsapp
# Verify token: AltitudeLabs@2026 (must match WHATSAPP_VERIFY_TOKEN in .env)

$ErrorActionPreference = "Stop"
Write-Host "Starting localtunnel -> localhost:8080 (subdomain relayvo-whatsapp-demo)"
Write-Host "Meta webhook URL: https://relayvo-whatsapp-demo.loca.lt/api/v1/webhooks/whatsapp"
npx --yes localtunnel --port 8080 --subdomain relayvo-whatsapp-demo
