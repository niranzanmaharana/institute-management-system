# Starts local IMS services one by one (infra → API → gateway → UI).
# Each app runs in its own window; this script waits until each is healthy before the next.
#
#   .\scripts\start-dev.ps1
#   .\scripts\start-dev.ps1 -SkipInfra
#   .\scripts\start-dev.ps1 -SkipMavenInstall
#   .\scripts\start-dev.ps1 -FullInfra
#   .\scripts\start-dev.ps1 -Only Api          # Infra | Api | Gateway | Ui | All
#   .\scripts\start-dev.cmd

[CmdletBinding()]
param(
  [switch] $FullInfra,
  [switch] $SkipInfra,
  [switch] $SkipMavenInstall,
  [ValidateSet("All", "Infra", "Api", "Gateway", "Ui")]
  [string] $Only = "All"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$infra = Join-Path $root "infra"
$api = Join-Path $root "ims-backend"
$ui = Join-Path $root "ims-ui"

function Write-Step {
  param([string] $Message)
  Write-Host ""
  Write-Host "=== $Message ===" -ForegroundColor Cyan
}

function Wait-HttpOk {
  param(
    [string] $Url,
    [string] $Name,
    [int] $TimeoutSeconds = 180
  )
  $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
  Write-Host "Waiting for $Name at $Url ..."
  while ((Get-Date) -lt $deadline) {
    try {
      $response = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 3
      if ($response.StatusCode -ge 200 -and $response.StatusCode -lt 300) {
        Write-Host "$Name is up." -ForegroundColor Green
        return
      }
    } catch {
      Start-Sleep -Seconds 2
    }
  }
  throw "$Name did not become ready within ${TimeoutSeconds}s ($Url)"
}

function Start-DevWindow {
  param(
    [string] $Title,
    [string] $WorkingDirectory,
    [string] $Command
  )
  $escapedDir = $WorkingDirectory.Replace("'", "''")
  $inner = "Set-Location '$escapedDir'; Write-Host '=== $Title ==='; $Command"
  Start-Process -FilePath "powershell.exe" -ArgumentList @(
    "-NoExit",
    "-Command",
    $inner
  )
}

function Test-ShouldRun {
  param([string] $Step)
  return ($Only -eq "All" -or $Only -eq $Step)
}

Write-Host "Repo: $root"
Write-Host "Mode: Only=$Only"

# --- 1) Infrastructure ---
if ((Test-ShouldRun "Infra") -and -not $SkipInfra) {
  Write-Step "1/4 Infrastructure (Docker)"
  if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker is not on PATH. Install Docker Desktop or run with -SkipInfra."
  }
  try {
    docker info 2>$null | Out-Null
  } catch {
    throw "Docker engine is not running. Start Docker Desktop, wait until it is idle, then retry."
  }
  Push-Location $infra
  try {
    if ($FullInfra) {
      Write-Host "Starting Compose (mysql + minio + jaeger)..."
      docker compose up -d
    } else {
      Write-Host "Starting MinIO only (local MySQL on 3306; skip Jaeger)..."
      docker compose up -d minio
    }
  } finally {
    Pop-Location
  }
} elseif ($SkipInfra -and ($Only -eq "All" -or $Only -eq "Infra")) {
  Write-Step "1/4 Infrastructure skipped (-SkipInfra)"
}

# --- Build once before apps ---
if (($Only -eq "All" -or $Only -eq "Api" -or $Only -eq "Gateway") -and -not $SkipMavenInstall) {
  Write-Step "Maven install (skip tests)"
  Push-Location $api
  try {
    mvn -pl ims-common,ims-api,ims-gateway -am install "-DskipTests"
    if ($LASTEXITCODE -ne 0) {
      throw "Maven install failed with exit code $LASTEXITCODE"
    }
  } finally {
    Pop-Location
  }
}

# --- 2) API (local profile) ---
# Use SPRING_PROFILES_ACTIVE instead of -Dspring-boot.run.profiles=... —
# PowerShell splits -Dspring-boot.run.* and Maven sees ".run.profiles=local" as a phase.
if (Test-ShouldRun "Api") {
  Write-Step "2/4 ims-api (:8080, profile=local)"
  Start-DevWindow -Title "IMS api :8080" -WorkingDirectory $api `
    -Command "`$env:SPRING_PROFILES_ACTIVE='local'; mvn -pl ims-api spring-boot:run"
  Wait-HttpOk -Url "http://localhost:8080/actuator/health" -Name "ims-api"
}

# --- 3) Gateway ---
if (Test-ShouldRun "Gateway") {
  Write-Step "3/4 ims-gateway (:8088, profile=local)"
  Start-DevWindow -Title "IMS gateway :8088" -WorkingDirectory $api `
    -Command "`$env:SPRING_PROFILES_ACTIVE='local'; mvn -pl ims-gateway spring-boot:run"
  Wait-HttpOk -Url "http://localhost:8088/actuator/health" -Name "ims-gateway"
}

# --- 4) UI ---
if (Test-ShouldRun "Ui") {
  Write-Step "4/4 Angular UI (:4200)"
  if (-not (Test-Path (Join-Path $ui "node_modules"))) {
    Write-Host "Installing npm dependencies..."
    Push-Location $ui
    try {
      npm install
      if ($LASTEXITCODE -ne 0) {
        throw "npm install failed with exit code $LASTEXITCODE"
      }
    } finally {
      Pop-Location
    }
  }
  Start-DevWindow -Title "IMS UI :4200" -WorkingDirectory $ui -Command "npm start"
  Wait-HttpOk -Url "http://localhost:4200" -Name "ims-ui" -TimeoutSeconds 120
}

Write-Host ""
Write-Host "Done. Leave the service windows open." -ForegroundColor Green
Write-Host "  UI:      http://localhost:4200/login"
Write-Host "  Gateway: http://localhost:8088"
Write-Host "  API:     http://localhost:8080/swagger-ui.html"
Write-Host "  MinIO:   http://localhost:9001  (minio / minio12345)"
Write-Host "Demo: admin-a / Password@123 (or admin-b)"
Write-Host "Stop:  .\scripts\stop-dev.ps1"
