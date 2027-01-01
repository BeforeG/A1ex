param(
    [switch]$NoBrowser
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$Host.UI.RawUI.WindowTitle = "A1ex - Local Personal AI Agent Harness"

$port = 18789
$url = "http://127.0.0.1:$port"
$healthUrl = "$url/api/v1/system/health"

$scriptDir = $PSScriptRoot
$jarCandidates = @(
    (Join-Path (Split-Path -Parent $scriptDir) "a1ex-server\target\a1ex-server-1.0.0.jar"),
    (Join-Path $scriptDir "a1ex-server-1.0.0.jar")
)

$jarPath = $jarCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $jarPath) {
    Write-Host "[A1ex] 未找到可执行 JAR 文件。" -ForegroundColor Red
    Write-Host "[A1ex] 请先在项目根目录运行：.\scripts\build-all.ps1" -ForegroundColor Yellow
    Read-Host "按回车键退出"
    exit 1
}

$javaCmd = Get-Command java -ErrorAction SilentlyContinue
if (-not $javaCmd) {
    Write-Host "[A1ex] 未检测到 Java 运行环境，请先安装 JDK 21 或 JRE 21。" -ForegroundColor Red
    Read-Host "按回车键退出"
    exit 1
}

# Check if A1ex is already running on port 18789
try {
    $existing = Invoke-RestMethod -Uri $healthUrl -TimeoutSec 2
    if ($existing.status -eq "UP") {
        Write-Host "[A1ex] 检测到本地服务已在运行，正在直接打开 $url ..." -ForegroundColor Green
        Start-Process $url
        exit 0
    }
} catch {
    # Not running yet; proceed to launch
}

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "  A1ex 本地个人智能体引擎正在启动..." -ForegroundColor Cyan
Write-Host "  JAR 路径：$jarPath" -ForegroundColor DarkGray
Write-Host "  访问地址：$url" -ForegroundColor Green
Write-Host "  等待后端健康检查就绪后将自动打开浏览器（关闭此窗口即退出服务）" -ForegroundColor Yellow
Write-Host "============================================================" -ForegroundColor Cyan
Write-Host ""

# Background process to open browser ONLY after /api/v1/system/health returns UP
$waiter = $null
if (-not $NoBrowser) {
    $waiter = Start-Process -FilePath "powershell.exe" -WindowStyle Hidden -PassThru -ArgumentList @(
        "-NoProfile",
        "-Command",
        "for (`$i = 0; `$i -lt 120; `$i++) { Start-Sleep -Milliseconds 500; try { `$h = Invoke-RestMethod -Uri '$healthUrl' -TimeoutSec 2; if (`$h.status -eq 'UP') { Start-Process '$url'; break } } catch {} }"
    )
}

try {
    & java -jar $jarPath
    $code = $LASTEXITCODE
} finally {
    if ($waiter -and -not $waiter.HasExited) {
        Stop-Process -Id $waiter.Id -Force -ErrorAction SilentlyContinue
    }
}

if ($code -ne 0) {
    Write-Host ""
    Write-Host "[A1ex] 服务异常退出（退出码：$code），请检查上方日志或确认 $port 端口未被占用。" -ForegroundColor Red
    Read-Host "按回车键退出"
    exit $code
}
