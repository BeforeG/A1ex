param(
    [switch]$NoBrowser,
    [switch]$BrowserTab
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$Host.UI.RawUI.WindowTitle = "A1ex - Local Personal AI Agent Harness"

$port = 18789
$url = "http://127.0.0.1:$port"
$healthUrl = "$url/api/v1/system/health"

$scriptDir = $PSScriptRoot
$rootDir = Split-Path -Parent $scriptDir
$jarCandidates = @(
    (Join-Path $rootDir "a1ex-server\target\a1ex-server-1.0.0.jar"),
    (Join-Path $scriptDir "a1ex-server-1.0.0.jar")
)

function Get-JavaMajorVersion([string]$JavaExe) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $JavaExe
    $psi.Arguments = "-version"
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.CreateNoWindow = $true
    $proc = [System.Diagnostics.Process]::Start($psi)
    if ($null -eq $proc) { return $null }
    try {
        $errTask = $proc.StandardError.ReadToEndAsync()
        $outTask = $proc.StandardOutput.ReadToEndAsync()
        if (-not $proc.WaitForExit(5000)) {
            try { $proc.Kill() } catch {}
            return $null
        }
        if ($proc.ExitCode -ne 0) { return $null }
        [System.Threading.Tasks.Task]::WaitAll(@($errTask, $outTask), 1500) | Out-Null
        $text = "$($errTask.Result)`n$($outTask.Result)"
        if ($text -match '(?im)(?:version\s+"|^(?:java|openjdk)\s+)(\d+)') {
            return [int]$Matches[1]
        }
        return $null
    } finally {
        $proc.Dispose()
    }
}

function Open-A1exWindow([string]$TargetUrl, [bool]$UseTab) {
    if (-not $UseTab) {
        $hosts = @(
            "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
            "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe",
            "$env:ProgramFiles\Google\Chrome\Application\chrome.exe",
            "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe"
        )
        $appHost = $hosts | Where-Object { Test-Path $_ } | Select-Object -First 1
        if ($appHost) {
            $profileDir = Join-Path $env:LOCALAPPDATA "A1ex\AppWindowProfile"
            New-Item -ItemType Directory -Force -Path $profileDir | Out-Null
            $argLine = "--app=`"$TargetUrl`" --user-data-dir=`"$profileDir`" --window-size=1420,900 --no-first-run --no-default-browser-check --disable-features=msEdgeSidebarV2"
            Start-Process -FilePath $appHost -ArgumentList $argLine
            return
        }
    }
    Start-Process $TargetUrl
}

function Test-HealthyA1ex([string]$UrlToCheck) {
    try {
        $h = Invoke-RestMethod -Uri $UrlToCheck -TimeoutSec 2 -MaximumRedirection 0
        if ($h.status -ne "UP") { return $false }
        if (-not $h.PSObject.Properties["service"] -or $h.service -ne "a1ex") { return $false }
        if (-not $h.PSObject.Properties["instanceId"] -or [string]::IsNullOrWhiteSpace([string]$h.instanceId)) { return $false }
        return $true
    } catch {
        return $false
    }
}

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

# Verify Java 21+ cleanly via ProcessStartInfo (avoids PS 5.1 stderr NativeCommandError)
$major = Get-JavaMajorVersion $javaCmd.Source
if ($null -eq $major) {
    Write-Host "[A1ex] 无法解析本地 Java 版本，请确认 JDK/JRE 21+ 可用。" -ForegroundColor Red
    Read-Host "按回车键退出"
    exit 1
}
if ($major -lt 21) {
    Write-Host "[A1ex] 当前 Java 版本为 $major，A1ex 需要 Java 21 或更高版本。" -ForegroundColor Red
    Read-Host "按回车键退出"
    exit 1
}

# Reuse running A1ex service only when strict identity verification passes
if (Test-HealthyA1ex $healthUrl) {
    Write-Host "[A1ex] 检测到本地 A1ex 服务已在运行 ($url)。" -ForegroundColor Green
    if (-not $NoBrowser) {
        Open-A1exWindow $url ([bool]$BrowserTab)
    }
    exit 0
}

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "  A1ex 本地个人智能体引擎正在启动..." -ForegroundColor Cyan
Write-Host "  JAR 路径：$jarPath" -ForegroundColor DarkGray
Write-Host "  访问地址：$url" -ForegroundColor Green
Write-Host "  健康检查就绪后将自动打开独立应用窗口（关闭此窗口即退出服务）" -ForegroundColor Yellow
Write-Host "============================================================" -ForegroundColor Cyan
Write-Host ""

$waiter = $null
if (-not $NoBrowser) {
    $useTabFlag = if ($BrowserTab) { '$true' } else { '$false' }
    $openScript = @"
`$ErrorActionPreference = 'SilentlyContinue'
`$sw = [System.Diagnostics.Stopwatch]::StartNew()
while (`$sw.Elapsed.TotalSeconds -lt 60) {
    Start-Sleep -Milliseconds 400
    try {
        `$h = Invoke-RestMethod -Uri '$healthUrl' -TimeoutSec 2 -MaximumRedirection 0
        if (`$h.status -eq 'UP' -and `$h.service -eq 'a1ex' -and -not [string]::IsNullOrWhiteSpace([string]`$h.instanceId)) {
            `$hosts = @(
                "`${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
                "`$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe",
                "`$env:ProgramFiles\Google\Chrome\Application\chrome.exe",
                "`${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe"
            )
            `$appHost = `$hosts | Where-Object { Test-Path `$_ } | Select-Object -First 1
            if (`$appHost -and -not $useTabFlag) {
                `$profileDir = Join-Path `$env:LOCALAPPDATA 'A1ex\AppWindowProfile'
                New-Item -ItemType Directory -Force -Path `$profileDir | Out-Null
                `$argLine = "--app=`"$url`" --user-data-dir=`"`$profileDir`" --window-size=1420,900 --no-first-run --no-default-browser-check --disable-features=msEdgeSidebarV2"
                Start-Process -FilePath `$appHost -ArgumentList `$argLine
            } else {
                Start-Process '$url'
            }
            break
        }
    } catch {}
}
"@
    $encoded = [Convert]::ToBase64String([System.Text.Encoding]::Unicode.GetBytes($openScript))
    $waiter = Start-Process -FilePath "powershell.exe" -WindowStyle Hidden -PassThru -ArgumentList @("-NoProfile", "-EncodedCommand", $encoded)
}

try {
    & $javaCmd.Source -jar $jarPath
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
