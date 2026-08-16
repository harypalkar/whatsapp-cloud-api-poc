# Start WhatsFlow API with REAL Meta WhatsApp (sends to Harish/Amit/Bharat phones)
# Usage: copy scripts\env.example to .env in repo root, fill WHATSAPP_TOKEN + WHATSAPP_PHONE_NUMBER_ID, then:
#   .\scripts\start-backend-meta.ps1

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
    Write-Host "Loaded .env from $envFile"
} else {
    Write-Warning ".env not found at $envFile - set WHATSAPP_TOKEN and WHATSAPP_PHONE_NUMBER_ID manually"
}

$env:WHATSAPP_PROVIDER_MODE = "META"
$env:WHATSFLOW_WHATSAPP_PROVIDER = "meta"
$env:DEMO_MODE = "true"

if (-not $env:WHATSAPP_TOKEN -and -not $env:WHATSAPP_ACCESS_TOKEN) {
    Write-Error "WHATSAPP_TOKEN is not set. Add it to .env or export before running."
}
if (-not $env:WHATSAPP_PHONE_NUMBER_ID) {
    Write-Error "WHATSAPP_PHONE_NUMBER_ID is not set."
}

Write-Host "Provider: $($env:WHATSFLOW_WHATSAPP_PROVIDER)"
Write-Host "Phone number ID: $($env:WHATSAPP_PHONE_NUMBER_ID)"
Write-Host "Token length: $($env:WHATSAPP_TOKEN.Length)"

Set-Location (Join-Path $root "whatsflow\apps\api")
mvn spring-boot:run '-Dspring-boot.run.profiles=local' '-DskipTests'
