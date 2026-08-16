# Send altitude_welcome_promo template to Harish (917506426501) via running API
# Requires: backend started with scripts\start-backend-meta.ps1

$ErrorActionPreference = "Stop"
$base = "http://localhost:8080/api"

$login = Invoke-RestMethod -Uri "$base/v1/auth/login" -Method POST -ContentType "application/json" `
    -Body '{"email":"demo@whatsflow.ai","password":"Demo@123"}'
$token = $login.data.accessToken
$headers = @{ Authorization = "Bearer $token" }

$ready = Invoke-RestMethod -Uri "$base/v1/demo/whatsapp/readiness" -Headers $headers
Write-Host "Readiness:" ($ready.data | ConvertTo-Json -Compress)
if (-not $ready.data.canDeliverToPhone) {
    Write-Error "Cannot deliver to phone. Fix blockers first (see readiness.blockers)."
}

$result = Invoke-RestMethod -Uri "$base/v1/demo/whatsapp/send-harish" -Method POST -Headers $headers `
    -ContentType "application/json" -Body '{"confirmReal":true}'
Write-Host ($result | ConvertTo-Json -Depth 6)
