param(
    [switch]$CreateDesktopShortcut
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)

$root = Split-Path -Parent $PSScriptRoot
$desktopDir = Join-Path $root "desktop"
$srcImgPath = Join-Path $root "web\public\a1ex-mark.png"
$icoPath = Join-Path $desktopDir "a1ex.ico"
$csPath = Join-Path $desktopDir "A1exLauncher.cs"
$exePath = Join-Path $root "A1ex.exe"

New-Item -ItemType Directory -Force -Path $desktopDir | Out-Null

# 1. Generate multi-resolution Windows icon (.ico):
#    - 16px & 32px: custom optically-corrected crisp vector emblem (wider A + >=2px terracotta dot for Tray/Taskbar clarity)
#    - 48/64/128/256px: rounded high-res renders from web\public\a1ex-mark.png
Add-Type -AssemblyName System.Drawing

function New-RoundedRectPath([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    return $p
}

function New-OpticalSmallIcon([int]$sz) {
    $bmp = New-Object System.Drawing.Bitmap($sz, $sz, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.Clear([System.Drawing.Color]::Transparent)

    $r = [float]([math]::Max(3, [math]::Round($sz * 0.24)))
    $bgPath = New-RoundedRectPath 0.5 0.5 ($sz - 1.0) ($sz - 1.0) $r
    $bgBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 27, 25, 23))
    $g.FillPath($bgBrush, $bgPath)

    # Subtle obsidian architectural rim
    $rimPen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(64, 244, 239, 230), 1.0)
    $g.DrawPath($rimPen, $bgPath)

    # Optically bolder folded-A chevron (spans ~62% width: ~10px on 16px, ~20px on 32px)
    $strokeW = if ($sz -le 16) { [float]2.1 } else { [float]3.6 }
    $pen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(255, 244, 239, 230), $strokeW)
    $pen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $pen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $pen.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round

    $cx = $sz * 0.5
    $topY = $sz * 0.20
    $botY = $sz * 0.80
    $halfW = $sz * 0.31
    $pts = [System.Drawing.PointF[]]@(
        (New-Object System.Drawing.PointF(($cx - $halfW), $botY)),
        (New-Object System.Drawing.PointF($cx, $topY)),
        (New-Object System.Drawing.PointF(($cx + $halfW), $botY))
    )
    $g.DrawLines($pen, $pts)

    # Warm terracotta anchor dot (>=2.5px on 16px, >=5px on 32px)
    $dotD = if ($sz -le 16) { [float]2.8 } else { [float]5.4 }
    $dotY = $sz * 0.66 - ($dotD * 0.5)
    $dotBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 197, 93, 59))
    $g.FillEllipse($dotBrush, ($cx - $dotD * 0.5), $dotY, $dotD, $dotD)

    $dotBrush.Dispose()
    $pen.Dispose()
    $rimPen.Dispose()
    $bgBrush.Dispose()
    $bgPath.Dispose()
    $g.Dispose()
    return $bmp
}

$srcImg = [System.Drawing.Image]::FromFile($srcImgPath)
$sizes = @(16, 32, 48, 64, 128, 256)
$pngBlobs = @()
try {
    foreach ($sz in $sizes) {
        if ($sz -le 32) {
            $bmp = New-OpticalSmallIcon $sz
        } else {
            $bmp = New-Object System.Drawing.Bitmap($sz, $sz, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
            $g = [System.Drawing.Graphics]::FromImage($bmp)
            $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
            $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
            $g.Clear([System.Drawing.Color]::Transparent)
            $r = [float]([math]::Max(2, [math]::Round($sz * 0.22)))
            $path = New-RoundedRectPath 0 0 $sz $sz $r
            $g.SetClip($path)
            $g.DrawImage($srcImg, 0, 0, $sz, $sz)
            $g.Dispose()
            $path.Dispose()
        }
        $ms = New-Object System.IO.MemoryStream
        $bmp.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png)
        $pngBlobs += ,($ms.ToArray())
        $ms.Dispose()
        $bmp.Dispose()
    }
} finally {
    $srcImg.Dispose()
}

$fs = [System.IO.File]::Create($icoPath)
$bw = New-Object System.IO.BinaryWriter($fs)
try {
    $bw.Write([UInt16]0)
    $bw.Write([UInt16]1)
    $bw.Write([UInt16]$sizes.Count)
    $offset = 6 + (16 * $sizes.Count)
    for ($i = 0; $i -lt $sizes.Count; $i++) {
        $sz = $sizes[$i]
        $blob = $pngBlobs[$i]
        $dim = if ($sz -eq 256) { [byte]0 } else { [byte]$sz }
        $bw.Write($dim)
        $bw.Write($dim)
        $bw.Write([byte]0)
        $bw.Write([byte]0)
        $bw.Write([UInt16]1)
        $bw.Write([UInt16]32)
        $bw.Write([UInt32]$blob.Length)
        $bw.Write([UInt32]$offset)
        $offset += $blob.Length
    }
    foreach ($blob in $pngBlobs) { $bw.Write($blob) }
} finally {
    $bw.Dispose()
    $fs.Dispose()
}
Write-Host "[Desktop] Generated icon (with optical 16/32px frames): $icoPath" -ForegroundColor Cyan

# 2. Compile native zero-console Windows Desktop Launcher (A1ex.exe)
$csc = "C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if (-not (Test-Path $csc)) {
    throw "Windows .NET Framework C# compiler not found at $csc"
}

& $csc /nologo /target:winexe /optimize+ /utf8output `
    "/win32icon:$icoPath" `
    "/out:$exePath" `
    /r:System.dll /r:System.Core.dll /r:System.Drawing.dll /r:System.Windows.Forms.dll /r:System.Web.Extensions.dll `
    $csPath
if ($LASTEXITCODE -ne 0) {
    throw "Failed to compile A1ex.exe (exit code $LASTEXITCODE)"
}
Write-Host "[Desktop] Built standalone launcher: $exePath" -ForegroundColor Green

# 3. Optionally create Desktop shortcut (A1ex.lnk)
if ($CreateDesktopShortcut) {
    $desktop = [Environment]::GetFolderPath("Desktop")
    $lnkPath = Join-Path $desktop "A1ex.lnk"
    $shell = New-Object -ComObject WScript.Shell
    $sc = $shell.CreateShortcut($lnkPath)
    $sc.TargetPath = $exePath
    $sc.WorkingDirectory = $root
    $sc.IconLocation = "$icoPath,0"
    $sc.Description = "A1ex — 本地个人 AI 智能体桌面工作台"
    $sc.Save()
    Write-Host "[Desktop] Created desktop shortcut: $lnkPath" -ForegroundColor Green
}
