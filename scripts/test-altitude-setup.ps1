# Quick check: backend up, webhook verify, Meta token valid, optional send to Harish.
# Usage:
#   1. Put fresh WHATSAPP_TOKEN + WHATSAPP_PHONE_NUMBER_ID in .env (repo root)
#   2. .\scripts\start-backend-meta.ps1
#   3. .\scripts\start-webhook-ngrok.ps1  (separate terminal)
#   4. .\scripts\test-altitude-setup.ps1
#   5. .\scripts\test-altitude-setup.ps1 -SendTest

param(
    [string]$NgrokWebhookBase = "https://overreach-wired-copper.ngrok-free.dev",
    [switch]$SendTest
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root ".env"

if (Test-Path $envFile) {
    Get-Content $envFile | ForEach-Object {
        if ($_ -match '^\s*#' -or $_ -match '^\s*$') { return }
        $pair = $_ -split '=', 2
        if ($pair.Length -eq 2) {
            $name = $pair[0].Trim()
            $value = $pair[1].Trim().Trim('"').Trim("'")
            [Environment]::SetEnvironmentVariable($name, $value, "Process")
        }
    }
    Write-Host "Loaded .env"
} else {
    Write-Warning ".env not found at $envFile"
}

$token = $env:WHATSAPP_TOKEN
if (-not $token) { $token = $env:WHATSAPP_ACCESS_TOKEN }
$phoneId = $env:WHATSAPP_PHONE_NUMBER_ID
$verify = if ($env:WHATSAPP_VERIFY_TOKEN) { $env:WHATSAPP_VERIFY_TOKEN } else { "AltitudeLabs@2026" }

Write-Host "`n=== 1. Backend health ==="
try {
    Invoke-RestMethod -Uri "http://localhost:8080/api/actuator/health" -TimeoutSec 8 | Out-Null
    Write-Host "OK  Backend on :8080"
} catch {
    Write-Host "FAIL  Start backend: .\scripts\start-backend-meta.ps1"
    exit 1
}

Write-Host "`n=== 2. Webhook verify (local) ==="
try {
    $enc = [uri]::EscapeDataString($verify)
    $local = Invoke-WebRequest -Uri "http://localhost:8080/webhook/whatsapp?hub.mode=subscribe&hub.verify_token=$enc&hub.challenge=1234567890" -UseBasicParsing -TimeoutSec 8
    if ($local.StatusCode -eq 200 -and $local.Content -eq "1234567890") {
        Write-Host "OK  Local /webhook/whatsapp verify"
    } else {
        Write-Host "WARN  Local verify returned $($local.StatusCode) $($local.Content)"
    }
} catch {
    Write-Host "FAIL  Local webhook: $($_.Exception.Message)"
}

if ($NgrokWebhookBase) {
    Write-Host "`n=== 3. Webhook verify (ngrok) ==="
    $ngrokUrl = "$NgrokWebhookBase/webhook/whatsapp?hub.mode=subscribe&hub.verify_token=$([uri]::EscapeDataString($verify))&hub.challenge=1234567890"
    try {
        $pub = Invoke-WebRequest -Uri $ngrokUrl -UseBasicParsing -TimeoutSec 15 -Headers @{ "ngrok-skip-browser-warning" = "1" }
        if ($pub.StatusCode -eq 200 -and $pub.Content -eq "1234567890") {
            Write-Host "OK  Public ngrok verify"
            Write-Host "    Meta Callback URL: $NgrokWebhookBase/webhook/whatsapp"
        } else {
            Write-Host "WARN  ngrok verify: $($pub.StatusCode) $($pub.Content)"
        }
    } catch {
        Write-Host "FAIL  ngrok not reachable - run .\scripts\start-webhook-ngrok.ps1 and update -NgrokWebhookBase"
    }
}

Write-Host "`n=== 4. Meta token (Graph API) ==="
if (-not $token -or -not $phoneId) {
    Write-Host "FAIL  Set WHATSAPP_TOKEN and WHATSAPP_PHONE_NUMBER_ID in .env"
    exit 1
}
Write-Host "    Phone number ID: $phoneId"
Write-Host "    Token length: $($token.Length)"
try {
    $graph = Invoke-RestMethod -Uri "https://graph.facebook.com/v23.0/$phoneId" -Headers @{ Authorization = "Bearer $token" } -TimeoutSec 15
    Write-Host "OK  Meta token valid - number: $($graph.display_phone_number)"
} catch {
    Write-Host "FAIL  Meta 401/invalid token - get a new token from Meta Developer Console / WhatsApp / API Setup"
    Write-Host "      Paste into .env as WHATSAPP_TOKEN=... then restart backend"
    exit 1
}

Write-Host "`n=== 5. App readiness ==="
try {
    $login = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/auth/login" -ContentType "application/json" -Body '{"email":"demo@whatsflow.ai","password":"Demo@123"}' -TimeoutSec 15
    $h = @{ Authorization = "Bearer $($login.data.accessToken)" }
    $ready = Invoke-RestMethod -Uri "http://localhost:8080/api/v1/demo/whatsapp/readiness" -Headers $h -TimeoutSec 15
    if ($ready.data.canDeliverToPhone) {
        Write-Host "OK  App can send REAL WhatsApp (provider=$($ready.data.provider))"
    } else {
        Write-Host "FAIL  App not ready: $($ready.data.blockers -join '; ')"
        Write-Host "      Restart backend after updating .env"
    }
} catch {
    Write-Host "WARN  App readiness check: $($_.Exception.Message)"
}

if ($SendTest) {
    Write-Host "`n=== 6. Send template to Harish (917506426501) ==="
    try {
        $r = Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/v1/demo/whatsapp/send-harish" -Headers $h -ContentType "application/json" -Body '{"confirmReal":true}' -TimeoutSec 30
        Write-Host "OK  Sent - check phone +91 7506426501"
        $r.data | ConvertTo-Json -Depth 4
    } catch {
        Write-Host "FAIL  Send failed - token expired or number not in Meta test recipients"
        if ($_.ErrorDetails) { Write-Host $_.ErrorDetails.Message }
    }
}

Write-Host "`n=== Next: full campaign flow ==="
Write-Host "1. Meta webhook URL: $NgrokWebhookBase/webhook/whatsapp"
Write-Host "2. Open http://127.0.0.1:4200 - Campaigns - Altitude Higher Level - Start (REAL)"
Write-Host "3. On phone: tap Strength, then Discover Forge, then link (needs ngrok running)"
Write-Host "4. Re-run with -SendTest to ping Harish with template only"
