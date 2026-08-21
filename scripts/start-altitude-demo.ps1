# Start Altitude Labs end-to-end demo (backend + ngrok + frontend hints)
# Usage: .\scripts\start-altitude-demo.ps1
#        .\scripts\start-altitude-demo.ps1 -BackendOnly
#        .\scripts\start-altitude-demo.ps1 -SkipNgrok

param(
    [switch]$BackendOnly,
    [switch]$SkipNgrok
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

Write-Host "`n=== Altitude Labs WhatsFlow demo ===" -ForegroundColor Cyan
Write-Host "1. Backend  -> http://localhost:8080"
Write-Host "2. ngrok    -> Meta webhook (Strength/Energy/Focus taps)"
Write-Host "3. Frontend -> http://127.0.0.1:4200 (run in another terminal: cd ..\Releyvo && npm run dev)"
Write-Host ""

# Kill stale backend on :8080
$existing = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
if ($existing) {
    Write-Host "Stopping existing process on :8080 (PID $($existing.OwningProcess))..."
    Stop-Process -Id $existing.OwningProcess -Force -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 2
}

if (-not $SkipNgrok) {
    $ngrok = Get-Process ngrok -ErrorAction SilentlyContinue
    if (-not $ngrok) {
        Write-Host "Starting ngrok in new window..."
        Start-Process powershell -ArgumentList "-NoExit", "-File", (Join-Path $PSScriptRoot "start-webhook-ngrok.ps1")
        Start-Sleep -Seconds 4
    } else {
        Write-Host "ngrok already running (PID $($ngrok.Id))"
    }
}

Write-Host "Starting backend (REAL Meta mode)..."
if ($BackendOnly) {
    & (Join-Path $PSScriptRoot "start-backend-meta.ps1")
} else {
    Start-Process powershell -ArgumentList "-NoExit", "-File", (Join-Path $PSScriptRoot "start-backend-meta.ps1")
    Write-Host "Waiting for backend health..."
    $ok = $false
    for ($i = 0; $i -lt 90; $i++) {
        try {
            Invoke-RestMethod -Uri "http://localhost:8080/api/actuator/health" -TimeoutSec 3 | Out-Null
            $ok = $true
            break
        } catch {
            Start-Sleep -Seconds 2
        }
    }
    if ($ok) {
        Write-Host "Backend is UP." -ForegroundColor Green
        & (Join-Path $PSScriptRoot "test-altitude-setup.ps1")
    } else {
        Write-Warning "Backend did not respond in time - check the backend window for errors."
    }
}
