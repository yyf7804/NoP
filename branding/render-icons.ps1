param([string]$ProjectRoot = (Split-Path -Parent $PSScriptRoot))

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

function Write-NoPIcon {
    param([int]$Size, [string]$Path, [bool]$Round = $false)

    $bitmap = [Drawing.Bitmap]::new($Size * 4, $Size * 4)
    $graphics = [Drawing.Graphics]::FromImage($bitmap)
    $tile = [Drawing.Drawing2D.GraphicsPath]::new()
    $letterN = [Drawing.Drawing2D.GraphicsPath]::new()
    $letterO = [Drawing.Drawing2D.GraphicsPath]::new()
    $letterP = [Drawing.Drawing2D.GraphicsPath]::new()
    $background = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#4737B8'))
    $white = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#FFF9F2'))
    $mint = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#5DE2A7'))
    try {
        $graphics.Clear([Drawing.Color]::Transparent)
        $graphics.SmoothingMode = [Drawing.Drawing2D.SmoothingMode]::AntiAlias
        $graphics.ScaleTransform(($Size * 4 / 108), ($Size * 4 / 108))
        if ($Round) {
            $tile.AddEllipse(0, 0, 108, 108)
        } else {
            $tile.AddArc(0, 0, 48, 48, 180, 90)
            $tile.AddArc(60, 0, 48, 48, 270, 90)
            $tile.AddArc(60, 60, 48, 48, 0, 90)
            $tile.AddArc(0, 60, 48, 48, 90, 90)
            $tile.CloseFigure()
        }
        $graphics.FillPath($background, $tile)

        $letterN.AddLines([Drawing.PointF[]]@(
            [Drawing.PointF]::new(12, 78), [Drawing.PointF]::new(12, 30),
            [Drawing.PointF]::new(22, 30), [Drawing.PointF]::new(42, 60),
            [Drawing.PointF]::new(42, 30), [Drawing.PointF]::new(52, 30),
            [Drawing.PointF]::new(52, 78), [Drawing.PointF]::new(42, 78),
            [Drawing.PointF]::new(22, 48), [Drawing.PointF]::new(22, 78)))
        $letterN.CloseFigure()
        $graphics.FillPath($white, $letterN)

        $letterO.StartFigure()
        $letterO.AddBezier(64, 43, 72, 43, 76, 49, 76, 58)
        $letterO.AddLine(76, 58, 76, 63)
        $letterO.AddBezier(76, 63, 76, 72, 72, 78, 64, 78)
        $letterO.AddBezier(64, 78, 56, 78, 52, 72, 52, 63)
        $letterO.AddLine(52, 63, 52, 58)
        $letterO.AddBezier(52, 58, 52, 49, 56, 43, 64, 43)
        $letterO.CloseFigure()
        $graphics.FillPath($mint, $letterO)
        $letterO.Reset()
        $letterO.StartFigure()
        $letterO.AddBezier(64, 52, 62, 52, 61, 54, 61, 58)
        $letterO.AddLine(61, 58, 61, 63)
        $letterO.AddBezier(61, 63, 61, 67, 62, 69, 64, 69)
        $letterO.AddBezier(64, 69, 66, 69, 67, 67, 67, 63)
        $letterO.AddLine(67, 63, 67, 58)
        $letterO.AddBezier(67, 58, 67, 54, 66, 52, 64, 52)
        $letterO.CloseFigure()
        $graphics.FillPath($background, $letterO)

        $letterP.StartFigure()
        $letterP.AddLines([Drawing.PointF[]]@(
            [Drawing.PointF]::new(79, 78), [Drawing.PointF]::new(79, 30),
            [Drawing.PointF]::new(91, 30)))
        $letterP.AddBezier(91, 30, 100, 30, 104, 35, 104, 45)
        $letterP.AddBezier(104, 45, 104, 55, 99, 60, 91, 60)
        $letterP.AddLines([Drawing.PointF[]]@(
            [Drawing.PointF]::new(91, 60), [Drawing.PointF]::new(88, 60),
            [Drawing.PointF]::new(88, 78), [Drawing.PointF]::new(79, 78)))
        $letterP.CloseFigure()
        $graphics.FillPath($white, $letterP)
        $letterP.Reset()
        $letterP.StartFigure()
        $letterP.AddLines([Drawing.PointF[]]@(
            [Drawing.PointF]::new(88, 40), [Drawing.PointF]::new(91, 40)))
        $letterP.AddBezier(91, 40, 94, 40, 96, 42, 96, 45)
        $letterP.AddBezier(96, 45, 96, 49, 94, 50, 91, 50)
        $letterP.AddLines([Drawing.PointF[]]@(
            [Drawing.PointF]::new(91, 50), [Drawing.PointF]::new(88, 50),
            [Drawing.PointF]::new(88, 40)))
        $letterP.CloseFigure()
        $graphics.FillPath($background, $letterP)

        $output = [Drawing.Bitmap]::new($Size, $Size)
        $downscale = [Drawing.Graphics]::FromImage($output)
        try {
            $downscale.CompositingMode = [Drawing.Drawing2D.CompositingMode]::SourceCopy
            $downscale.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
            $downscale.PixelOffsetMode = [Drawing.Drawing2D.PixelOffsetMode]::HighQuality
            $downscale.DrawImage($bitmap, 0, 0, $Size, $Size)
            $output.Save($Path, [Drawing.Imaging.ImageFormat]::Png)
        } finally {
            $downscale.Dispose()
            $output.Dispose()
        }
    } finally {
        $mint.Dispose()
        $white.Dispose()
        $background.Dispose()
        $letterP.Dispose()
        $letterO.Dispose()
        $letterN.Dispose()
        $tile.Dispose()
        $graphics.Dispose()
        $bitmap.Dispose()
    }
}

foreach ($density in @(
    @{ Name = 'mdpi'; Size = 48 }, @{ Name = 'hdpi'; Size = 72 },
    @{ Name = 'xhdpi'; Size = 96 }, @{ Name = 'xxhdpi'; Size = 144 },
    @{ Name = 'xxxhdpi'; Size = 192 })) {
    $directory = Join-Path $ProjectRoot "app\src\main\res\mipmap-$($density.Name)"
    New-Item -ItemType Directory -Force -Path $directory | Out-Null
    Write-NoPIcon -Size $density.Size -Path (Join-Path $directory 'ic_launcher.png')
    Write-NoPIcon -Size $density.Size -Path (Join-Path $directory 'ic_launcher_round.png') -Round $true
}
Write-NoPIcon -Size 1024 -Path (Join-Path $PSScriptRoot 'nop-icon.png')
Write-NoPIcon -Size 256 -Path (Join-Path $PSScriptRoot 'nop-icon-preview.png')
