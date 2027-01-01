param(
    [switch]$SkipTests
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

Write-Host "[1/3] Building React/TypeScript frontend (web/)..." -ForegroundColor Cyan
Push-Location (Join-Path $root "web")
try {
    npm ci
    npm run typecheck
    if (-not $SkipTests) {
        npm test
    }
    npm run build
} finally {
    Pop-Location
}

Write-Host "[2/3] Building multi-module Java 21 backend & bundling Fat JAR..." -ForegroundColor Cyan
Push-Location $root
try {
    if ($SkipTests) {
        .\mvnw.cmd clean package -DskipTests
    } else {
        .\mvnw.cmd clean verify
    }
} finally {
    Pop-Location
}

$jar = Join-Path $root "a1ex-server\target\a1ex-server-1.0.0.jar"
if (-not (Test-Path $jar)) {
    throw "Expected Fat JAR not found at $jar"
}
$sizeMb = [math]::Round((Get-Item $jar).Length / 1MB, 1)
Write-Host "[3/3] Build complete! Executable JAR: $jar ($sizeMb MB)" -ForegroundColor Green
Write-Host "Launch with: java -jar `"$jar`"  OR double-click scripts\start-a1ex.bat" -ForegroundColor Green
