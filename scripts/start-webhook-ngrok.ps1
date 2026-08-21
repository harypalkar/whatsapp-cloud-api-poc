# Expose local WhatsFlow API (port 8080) to Meta via ngrok.
# Prerequisite: ngrok authtoken configured once:
#   ngrok config add-authtoken <your-token>
#
# Meta → WhatsApp → Configuration → Webhook:
#   Callback URL: https://<your-ngrok-host>/webhook/whatsapp
#   Verify token: AltitudeLabs@2026  (must match WHATSAPP_VERIFY_TOKEN in .env)
#
# Free ngrok gives a random *.ngrok-free.dev host each session — copy the HTTPS URL
# from the ngrok terminal and append /webhook/whatsapp

$ErrorActionPreference = "Stop"
Write-Host "Starting ngrok -> http://localhost:8080"
Write-Host "After ngrok starts, set Meta Callback URL to:"
Write-Host "  https://<ngrok-host>/webhook/whatsapp"
Write-Host "Verify token: AltitudeLabs@2026"
Write-Host ""
ngrok http 8080
