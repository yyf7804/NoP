param([string]$ProjectRoot = (Split-Path -Parent $PSScriptRoot))

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

function New-NoPWordmarkPaths {
    $fontFamily = [Drawing.FontFamily]::new('Segoe UI')
    $format = [Drawing.StringFormat]::GenericTypographic
    $glyphs = [System.Collections.Generic.List[object]]::new()
    $cursor = 0.0
    $minY = [double]::PositiveInfinity
    $maxY = [double]::NegativeInfinity
    try {
        foreach ($character in @('N', 'o', 'P')) {
            $path = [Drawing.Drawing2D.GraphicsPath]::new()
            $path.AddString($character, $fontFamily, [int][Drawing.FontStyle]::Bold, 52,
                [Drawing.PointF]::new(0, 0), $format)
            $bounds = $path.GetBounds()
            $glyphs.Add([pscustomobject]@{
                Character = $character
                Path = $path
                Bounds = $bounds
                Left = $cursor
            })
            $minY = [Math]::Min($minY, [double]$bounds.Top)
            $maxY = [Math]::Max($maxY, [double]$bounds.Bottom)
            $cursor += $bounds.Width + 2.5
        }

        $totalWidth = $cursor - 2.5
        $scale = 82.0 / $totalWidth
        $offsetX = 54.0 - ($totalWidth * $scale / 2.0)
        $offsetY = 54.0 - (($maxY - $minY) * $scale / 2.0)
        foreach ($glyph in $glyphs) {
            $position = [Drawing.Drawing2D.Matrix]::new()
            $finalScale = [Drawing.Drawing2D.Matrix]::new()
            try {
                $position.Translate(($glyph.Left - $glyph.Bounds.X), (-$minY))
                $glyph.Path.Transform($position)
                $finalScale.Scale($scale, $scale)
                $finalScale.Translate($offsetX, $offsetY, [Drawing.Drawing2D.MatrixOrder]::Append)
                $glyph.Path.Transform($finalScale)
            } finally {
                $position.Dispose()
                $finalScale.Dispose()
            }
        }
        return ,$glyphs.ToArray()
    } catch {
        foreach ($glyph in $glyphs) { $glyph.Path.Dispose() }
        throw
    } finally {
        $fontFamily.Dispose()
    }
}

function Write-NoPIcon {
    param([int]$Size, [string]$Path, [bool]$Round = $false)

    $wordmark = New-NoPWordmarkPaths
    $bitmap = [Drawing.Bitmap]::new($Size * 4, $Size * 4)
    $graphics = [Drawing.Graphics]::FromImage($bitmap)
    $tile = [Drawing.Drawing2D.GraphicsPath]::new()
    $background = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#182234'))
    $white = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#F7F8FC'))
    $mint = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#55DDBB'))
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
        foreach ($glyph in $wordmark) {
            $brush = if ($glyph.Character -eq 'o') { $mint } else { $white }
            $graphics.FillPath($brush, $glyph.Path)
        }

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
        $tile.Dispose()
        $graphics.Dispose()
        $bitmap.Dispose()
        foreach ($glyph in $wordmark) { $glyph.Path.Dispose() }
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
