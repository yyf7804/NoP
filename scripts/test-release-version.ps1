#Requires -Version 5.1
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'release-version.ps1')
$script:checks = 0

function Assert-NoPAllowed {
    param([scriptblock]$Action)
    & $Action
    $script:checks++
}

function Assert-NoPRejected {
    param([scriptblock]$Action)
    $rejected = $false
    try { & $Action } catch { $rejected = $true }
    if (-not $rejected) { throw 'A disallowed release sequence was accepted.' }
    $script:checks++
}

Assert-NoPAllowed { Confirm-NoPVersionSequence '1.0.6' 32 '1.0.5' 31 }
Assert-NoPAllowed { Confirm-NoPVersionSequence '1.0.10' 36 '1.0.9' 35 }
Assert-NoPAllowed { Confirm-NoPVersionSequence '1.1.0' 32 '1.0.5' 31 -Increment Minor }
Assert-NoPAllowed { Confirm-NoPVersionSequence '2.0.0' 32 '1.0.5' 31 -Increment Major }
Assert-NoPAllowed { Confirm-NoPVersionSequence '1.0.0' 26 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.7' 32 '1.0.5' 31 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.6' 33 '1.0.5' 31 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.5' 31 '1.0.5' 31 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.4' 32 '1.0.5' 31 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.1.0' 32 '1.0.5' 31 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.2.0' 32 '1.0.5' 31 -Increment Minor }
Assert-NoPRejected { Confirm-NoPVersionSequence '3.0.0' 32 '1.0.5' 31 -Increment Major }
Assert-NoPRejected { Confirm-NoPVersionSequence '2.0.1' 32 '1.0.5' 31 -Increment Major }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.1' 1 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.0' 0 }
Assert-NoPRejected { Confirm-NoPVersionSequence '01.0.6' 32 '1.0.5' 31 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.6-beta' 32 '1.0.5' 31 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.6' 32 '1.0.5' 0 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.6' 32 '1.0.5' ([int]::MaxValue) }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.0' 32 '1.0.2147483647' 31 }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.0' 32 '1.2147483647.0' 31 -Increment Minor }
Assert-NoPRejected { Confirm-NoPVersionSequence '1.0.0' 32 '2147483647.0.0' 31 -Increment Major }
Assert-NoPRejected { Read-NoPVersion '2147483648.0.0' }

$gradle = "versionCode 31`nversionName `"1.0.5`"`n"
$parsed = Read-NoPGradleVersion $gradle
if ($parsed.Name -cne '1.0.5' -or $parsed.Code -ne 31) { throw 'Gradle version parsing failed.' }
$script:checks++
Assert-NoPRejected { Read-NoPGradleVersion 'versionCode 31' }
Assert-NoPRejected { Read-NoPGradleVersion "versionCode 0`nversionName '1.0.5'" }
Assert-NoPRejected { Read-NoPGradleVersion "versionCode 2147483648`nversionName '1.0.5'" }

# Parse all release scripts and load only the network orchestration function for mocks.
$publishAst = $null
foreach ($name in @('publish-release.ps1', 'release-version.ps1', 'test-release-version.ps1')) {
    $tokens = $null
    $errors = $null
    $ast = [Management.Automation.Language.Parser]::ParseFile(
        (Join-Path $PSScriptRoot $name), [ref]$tokens, [ref]$errors)
    if ($errors.Count -ne 0) { throw "PowerShell parser rejected $name." }
    if ($name -eq 'publish-release.ps1') { $publishAst = $ast }
    $script:checks++
}
$function = $publishAst.Find({
    param($node)
    $node -is [Management.Automation.Language.FunctionDefinitionAst] -and
        $node.Name -eq 'Confirm-ReleaseVersionSequence'
}, $true)
if ($null -eq $function) { throw 'Release sequence integration function is missing.' }
. ([scriptblock]::Create($function.Extent.Text))

$repository = 'yyf7804/NoP'
$GhPath = 'mock-gh'
$script:latest = [pscustomobject]@{
    ExitCode = 0
    Text = '{"draft":false,"prerelease":false,"tag_name":"v1.0.5"}'
}
$script:publishedSource = $gradle
$script:base64LineBreaks = $false
function Invoke-Native {
    param([string]$Executable, [string[]]$CliArguments)
    if ($Executable -cne 'mock-gh' -or $CliArguments.Count -ne 2 -or
            $CliArguments[0] -cne 'api' -or $CliArguments[1] -cne 'repos/yyf7804/NoP/releases/latest') {
        throw 'Unexpected latest-release request.'
    }
    return $script:latest
}
function Invoke-Gh {
    param([string[]]$CliArguments)
    if ($CliArguments.Count -ne 4 -or $CliArguments[0] -cne 'api' -or
            $CliArguments[1] -cne 'repos/yyf7804/NoP/contents/app/build.gradle?ref=v1.0.5' -or
            $CliArguments[2] -cne '--jq' -or $CliArguments[3] -cne '.content') {
        throw 'Unexpected published-source request.'
    }
    $bytes = [Text.Encoding]::UTF8.GetBytes($script:publishedSource)
    if ($script:base64LineBreaks) {
        return [Convert]::ToBase64String($bytes, [Base64FormattingOptions]::InsertLineBreaks) + "`r`n"
    }
    return [Convert]::ToBase64String($bytes)
}

Assert-NoPAllowed { Confirm-ReleaseVersionSequence '1.0.6' 32 Patch }
$script:publishedSource = [char]0xfeff + "plugins { id 'com.android.application' }`r`n" +
    "android {`r`n    defaultConfig {`r`n        versionCode 31`r`n        versionName '1.0.5'`r`n    }`r`n}`r`n"
$script:base64LineBreaks = $true
Assert-NoPAllowed { Confirm-ReleaseVersionSequence '1.0.6' 32 Patch }
$script:base64LineBreaks = $false
$script:publishedSource = $gradle
Assert-NoPAllowed {
    $null = 'unrelated capture' -match '(unrelated)'
    Confirm-ReleaseVersionSequence '1.0.6' 32 Patch
}
Assert-NoPRejected { Confirm-ReleaseVersionSequence '1.0.7' 32 Patch }
Assert-NoPRejected { Confirm-ReleaseVersionSequence '1.0.6' 33 Patch }
$script:publishedSource = "versionCode 31`nversionName '1.0.4'"
Assert-NoPRejected { Confirm-ReleaseVersionSequence '1.0.6' 32 Patch }
$script:latest = [pscustomobject]@{ ExitCode = 0; Text = '{"draft":true,"prerelease":false,"tag_name":"v1.0.5"}' }
Assert-NoPRejected { Confirm-ReleaseVersionSequence '1.0.6' 32 Patch }
$script:latest = [pscustomobject]@{ ExitCode = 0; Text = '{"draft":false,"prerelease":true,"tag_name":"v1.0.5"}' }
Assert-NoPRejected { Confirm-ReleaseVersionSequence '1.0.6' 32 Patch }
$script:latest = [pscustomobject]@{ ExitCode = 0; Text = '{"draft":false,"prerelease":false,"tag_name":"v1.0.5-beta"}' }
Assert-NoPRejected { Confirm-ReleaseVersionSequence '1.0.6' 32 Patch }
$script:latest = [pscustomobject]@{ ExitCode = 1; Text = 'connection failed' }
Assert-NoPRejected { Confirm-ReleaseVersionSequence '1.0.6' 32 Patch }
$script:latest = [pscustomobject]@{ ExitCode = 1; Text = 'HTTP 404 Not Found' }
Assert-NoPAllowed { Confirm-ReleaseVersionSequence '1.0.0' 26 Patch }
Assert-NoPRejected { Confirm-ReleaseVersionSequence '1.0.6' 32 Patch }

# Execute the real published-release branch with mocks. It must verify existing assets
# and return before either version sequencing or network writes are attempted.
$publishText = $publishAst.Extent.Text
$branchStart = $publishText.IndexOf('    $release = Get-Release $tag -AllowMissing', [StringComparison]::Ordinal)
$branchEnd = $publishText.IndexOf('    # Resume an identical partial draft', $branchStart,
    [StringComparison]::Ordinal)
if ($branchStart -lt 0 -or $branchEnd -le $branchStart) {
    throw 'Cannot locate the published-release retry branch.'
}
$publishedBranch = [scriptblock]::Create($publishText.Substring($branchStart, $branchEnd - $branchStart))
$tag = 'v1.0.6'
$versionName = '1.0.6'
$versionCode = 32
$VersionIncrement = 'Patch'
$commit = '0123456789012345678901234567890123456789'
$notes = 'Identical release notes'
$stageDirectory = 'mock-stage'
$files = @('NoP-1.0.6-debug.apk', 'update.json', 'SHA256SUMS.txt')
$script:sourceChecks = 0
$script:assetChecks = 0
function Get-Release {
    param([string]$Tag, [switch]$AllowMissing)
    return [pscustomobject]@{
        isDraft = $false
        body = 'Identical release notes'
        url = 'https://github.com/yyf7804/NoP/releases/tag/v1.0.6'
    }
}
function Confirm-ReleaseVersionSequence { throw 'An identical published retry must not increment versions.' }
function Invoke-Gh { throw 'An identical published retry must not perform network writes.' }
function Confirm-SourceTarget {
    param($Release, [string]$Commit, [string]$Tag)
    $script:sourceChecks++
}
function Normalize-Notes {
    param([string]$Text)
    return $Text.Replace("`r`n", "`n").Replace("`r", "`n").TrimEnd()
}
function Confirm-Assets {
    param($Release, $Files, [string]$Tag, [string]$StageDirectory)
    if ($Files.Count -ne 3 -or $Files[0] -cne 'NoP-1.0.6-debug.apk' -or
            $Files[1] -cne 'update.json' -or $Files[2] -cne 'SHA256SUMS.txt') {
        throw 'Published retry must still verify all three original release assets.'
    }
    $script:assetChecks++
}
$retry = & $publishedBranch
if ($retry.Status -cne 'already-published' -or $script:sourceChecks -ne 1 -or $script:assetChecks -ne 1) {
    throw 'Published-release retry did not preserve source and asset verification.'
}
$script:checks++

Write-Output "$script:checks release version checks passed without network access."
