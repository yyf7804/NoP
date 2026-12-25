param([string]$ProjectRoot = (Split-Path -Parent $PSScriptRoot))

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

function Write-NoPIcon {
    param([int]$Size, [string]$Path, [bool]$Round = $false)

    $bitmap = [Drawing.Bitmap]::new($Size * 4, $Size * 4)
    $graphics = [Drawing.Graphics]::FromImage($bitmap)
    $tile = [Drawing.Drawing2D.GraphicsPath]::new()
    $letter = [Drawing.Drawing2D.GraphicsPath]::new()
    $play = [Drawing.Drawing2D.GraphicsPath]::new()
    $background = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#111A2D'))
    $white = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#F5FAFF'))
    $pen = [Drawing.Pen]::new([Drawing.ColorTranslator]::FromHtml('#51E6C1'), 9)
    $pen.StartCap = [Drawing.Drawing2D.LineCap]::Round
    $pen.EndCap = [Drawing.Drawing2D.LineCap]::Round
    $pen.LineJoin = [Drawing.Drawing2D.LineJoin]::Round
    try {
        $graphics.Clear([Drawing.Color]::Transparent)
        $graphics.SmoothingMode = [Drawing.Drawing2D.SmoothingMode]::AntiAlias
        $graphics.ScaleTransform(($Size * 4 / 72), ($Size * 4 / 72))
        if ($Round) {
            $tile.AddEllipse(0, 0, 72, 72)
        } else {
            $tile.AddArc(0, 0, 32, 32, 180, 90)
            $tile.AddArc(40, 0, 32, 32, 270, 90)
            $tile.AddArc(40, 40, 32, 32, 0, 90)
            $tile.AddArc(0, 40, 32, 32, 90, 90)
            $tile.CloseFigure()
        }
        $graphics.FillPath($background, $tile)
        $graphics.TranslateTransform(-18, -18)
        $graphics.TranslateTransform(54, 54)
        $graphics.ScaleTransform(0.94, 0.94)
        $graphics.TranslateTransform(-54, -54)
        $letter.AddLines([Drawing.PointF[]]@(
            [Drawing.PointF]::new(30, 72), [Drawing.PointF]::new(30, 36),
            [Drawing.PointF]::new(58, 72), [Drawing.PointF]::new(58, 36)))
        $graphics.DrawPath($pen, $letter)
        $play.AddBezier(69.8, 43.2, 68.7, 42.4, 67.5, 43.1, 67.5, 44.4)
        $play.AddLine(67.5, 44.4, 67.5, 63.6)
        $play.AddBezier(67.5, 63.6, 67.5, 64.9, 68.7, 65.6, 69.8, 64.8)
        $play.AddLine(69.8, 64.8, 81.9, 55.3)
        $play.AddBezier(81.9, 55.3, 82.8, 54.6, 82.8, 53.4, 81.9, 52.7)
        $play.CloseFigure()
        $graphics.FillPath($white, $play)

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
        $pen.Dispose()
        $white.Dispose()
        $background.Dispose()
        $play.Dispose()
        $letter.Dispose()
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
