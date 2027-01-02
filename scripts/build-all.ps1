param(
    [switch]$SkipTests,
    [switch]$CreateDesktopShortcut
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

function Invoke-Checked([string]$Label, [scriptblock]$Action) {
    & $Action
    if ($LASTEXITCODE -ne 0) {
        throw "$Label failed with exit code $LASTEXITCODE"
    }
}

Write-Host "[1/4] Building React/TypeScript frontend (web/)..." -ForegroundColor Cyan
Push-Location (Join-Path $root "web")
try {
    Invoke-Checked "npm ci" { npm ci }
    Invoke-Checked "npm run typecheck" { npm run typecheck }
    if (-not $SkipTests) {
        Invoke-Checked "npm test" { npm test }
    }
    Invoke-Checked "npm run build" { npm run build }
} finally {
    Pop-Location
}

Write-Host "[2/4] Building multi-module Java 21 backend & bundling Fat JAR..." -ForegroundColor Cyan
Push-Location $root
try {
    if ($SkipTests) {
        Invoke-Checked "mvnw clean package" { .\mvnw.cmd clean package -DskipTests }
    } else {
        Invoke-Checked "mvnw clean verify" { .\mvnw.cmd clean verify }
    }
} finally {
    Pop-Location
}

$jar = Join-Path $root "a1ex-server\target\a1ex-server-1.0.0.jar"
if (-not (Test-Path $jar)) {
    throw "Expected Fat JAR not found at $jar"
}

Write-Host "[3/4] Building standalone Windows desktop launcher (A1ex.exe)..." -ForegroundColor Cyan
$desktopScript = Join-Path $PSScriptRoot "build-desktop.ps1"
if (Test-Path $desktopScript) {
    if ($CreateDesktopShortcut) {
        & $desktopScript -CreateDesktopShortcut
    } else {
        & $desktopScript
    }
}

$sizeMb = [math]::Round((Get-Item $jar).Length / 1MB, 1)
Write-Host "[4/4] Build complete! Executable JAR: $jar ($sizeMb MB)" -ForegroundColor Green
Write-Host "Launch desktop app: double-click A1ex.exe  OR  scripts\start-a1ex.bat" -ForegroundColor Green
