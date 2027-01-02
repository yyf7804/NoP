#Requires -Version 5.1
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$ApkPath,
    [Parameter(Mandatory = $true)][string]$NotesPath,
    [string]$GhPath = 'gh',
    [string]$AaptPath,
    [string]$ApksignerPath,
    [ValidateSet('Patch', 'Minor', 'Major')][string]$VersionIncrement = 'Patch',
    [ValidatePattern('^[a-fA-F0-9]{64}$')]
    [string]$ExpectedSignerSha256 = '132af49b6ca7a7f79a589513ea973dadd68b855fa6570334f5f7feff5f7054d8'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repository = 'yyf7804/NoP'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
. (Join-Path $PSScriptRoot 'release-version.ps1')
$utf8 = [Text.UTF8Encoding]::new($false)
if (Test-Path -LiteralPath $GhPath -PathType Leaf) {
    $GhPath = (Get-Item -LiteralPath $GhPath).FullName
} else {
    $GhPath = (Get-Command $GhPath -CommandType Application -ErrorAction Stop |
        Select-Object -First 1).Source
}

function Invoke-Native {
    param([string]$Executable, [string[]]$CliArguments)
    $savedPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $output = @(& $Executable @CliArguments 2>&1)
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $savedPreference
    }
    [pscustomobject]@{
        ExitCode = $exitCode
        Text = (($output | ForEach-Object { $_.ToString() }) -join "`n").Trim()
    }
}

function Invoke-Gh {
    param([string[]]$CliArguments)
    $result = Invoke-Native $GhPath $CliArguments
    if ($result.ExitCode -ne 0) {
        # Never echo raw CLI output, arguments, environment, or credentials.
        throw "GitHub CLI operation '$($CliArguments[0])' failed (exit $($result.ExitCode)). Check gh auth status and repository access."
    }
    return $result.Text
}

function Invoke-Git {
    param([string[]]$CliArguments)
    $result = Invoke-Native 'git' (@('-c', "safe.directory=$projectRoot", '-C', $projectRoot) + $CliArguments)
    if ($result.ExitCode -ne 0) {
        throw "Git operation '$($CliArguments[0])' failed (exit $($result.ExitCode))."
    }
    return $result.Text
}

function Optional-Property {
    param($Object, [string]$Name)
    if ($null -ne $Object) {
        $property = $Object.PSObject.Properties[$Name]
        if ($null -ne $property) { return $property.Value }
    }
    return $null
}

function Normalize-Notes {
    param([string]$Text)
    return $Text.Replace("`r`n", "`n").Replace("`r", "`n").TrimEnd()
}

function Find-BuildTool {
    param([string]$ExplicitPath, [string]$Name)
    if ($ExplicitPath) {
        return (Get-Item -LiteralPath $ExplicitPath -ErrorAction Stop).FullName
    }
    $command = Get-Command $Name -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($null -ne $command) { return $command.Source }
    $sdkRoots = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT,
        (Join-Path $projectRoot '..\.build-tools\android-sdk'))
    foreach ($sdkRoot in $sdkRoots) {
        if (-not $sdkRoot) { continue }
        $buildTools = Join-Path $sdkRoot 'build-tools'
        if (-not (Test-Path -LiteralPath $buildTools -PathType Container)) { continue }
        foreach ($version in @(Get-ChildItem -LiteralPath $buildTools -Directory |
                Sort-Object Name -Descending)) {
            foreach ($extension in @('.exe', '.bat', '')) {
                $candidate = Join-Path $version.FullName ($Name + $extension)
                if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
            }
        }
    }
    throw "Android build tool '$Name' is required. Set the SDK environment or pass its explicit path."
}

function Get-Release {
    param([string]$Tag, [switch]$AllowMissing)
    $result = Invoke-Native $GhPath @('release', 'view', $Tag, '--repo', $repository,
        '--json', 'tagName,targetCommitish,isDraft,isPrerelease,assets,url,body')
    if ($result.ExitCode -ne 0) {
        if ($AllowMissing -and $result.Text -match '(?i)release not found|HTTP 404|404 Not Found') {
            return $null
        }
        throw 'Cannot inspect release. Check GitHub authentication, repository access, and connectivity.'
    }
    return ($result.Text | ConvertFrom-Json)
}

function Confirm-ReleaseVersionSequence {
    param([string]$VersionName, [int]$VersionCode, [string]$Increment)
    $result = Invoke-Native $GhPath @('api', "repos/$repository/releases/latest")
    if ($result.ExitCode -ne 0) {
        if ($result.Text -match '(?i)HTTP 404|404 Not Found') {
            Confirm-NoPVersionSequence -VersionName $VersionName -VersionCode $VersionCode `
                -Increment $Increment
            return
        }
        throw 'Cannot inspect the latest stable version. Check GitHub authentication and connectivity.'
    }
    $latest = $result.Text | ConvertFrom-Json
    if ($latest.draft -or $latest.prerelease -or $latest.tag_name -notmatch '^v([0-9]+\.[0-9]+\.[0-9]+)$') {
        throw 'The latest stable release does not have a valid NoP version tag.'
    }
    $previousName = $Matches[1]
    $ref = [uri]::EscapeDataString([string]$latest.tag_name)
    $encoded = Invoke-Gh @('api', "repos/$repository/contents/app/build.gradle?ref=$ref", '--jq', '.content')
    try {
        $publishedGradle = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($encoded))
        $previous = Read-NoPGradleVersion $publishedGradle
    } catch {
        throw 'Cannot read version metadata from the latest stable source tag.'
    }
    if ($previous.Name -cne $previousName) {
        throw 'The latest stable tag and its source version disagree.'
    }
    Confirm-NoPVersionSequence -VersionName $VersionName -VersionCode $VersionCode `
        -PreviousVersionName $previous.Name -PreviousVersionCode $previous.Code -Increment $Increment
}

function Confirm-SourceTarget {
    param($Release, [string]$Commit, [string]$Tag)
    if ($Release.isPrerelease) { throw 'An existing prerelease uses this version tag; refusing to change its status.' }
    if ($Release.isDraft) {
        if ($Release.targetCommitish -ne $Commit) {
            throw 'The existing draft targets a different commit. Resolve that draft before retrying.'
        }
        return
    }
    # A published release may store "main" rather than a SHA in targetCommitish.
    # Resolve its tag, including an annotated tag, before accepting an identical retry.
    $ref = (Invoke-Gh @('api', "repos/$repository/git/ref/tags/$Tag")) | ConvertFrom-Json
    $tagObject = $ref.object
    for ($depth = 0; $tagObject.type -eq 'tag' -and $depth -lt 8; $depth++) {
        $annotated = (Invoke-Gh @('api', "repos/$repository/git/tags/$($tagObject.sha)")) | ConvertFrom-Json
        $tagObject = $annotated.object
    }
    if ($tagObject.type -ne 'commit' -or $tagObject.sha -ne $Commit) {
        throw 'The published version belongs to another source commit. Increase the version; do not replace it.'
    }
}

function Confirm-Asset {
    param($Asset, [IO.FileInfo]$LocalFile, [string]$Tag, [string]$StageDirectory)
    if ([long]$Asset.size -ne $LocalFile.Length) {
        throw "Asset size differs: $($LocalFile.Name). Existing assets will not be overwritten."
    }
    $expected = (Get-FileHash -LiteralPath $LocalFile.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $digest = [string](Optional-Property $Asset 'digest')
    if (-not $digest) {
        # Older gh versions omit digest from `release view --json assets`.
        $apiUrl = [string](Optional-Property $Asset 'apiUrl')
        if ($apiUrl -match '^https://api\.github\.com/(repos/yyf7804/NoP/releases/assets/[0-9]+)$') {
            $details = (Invoke-Gh @('api', $Matches[1])) | ConvertFrom-Json
            $digest = [string](Optional-Property $details 'digest')
        }
    }
    if ($digest) {
        if ($digest.ToLowerInvariant() -ne "sha256:$expected") {
            throw "Asset digest differs: $($LocalFile.Name). Existing assets will not be overwritten."
        }
        return
    }
    # If the server has no digest, compare actual bytes. This also works for drafts.
    $verifyDirectory = Join-Path $StageDirectory ('verify-' + [Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $verifyDirectory | Out-Null
    $null = Invoke-Gh @('release', 'download', $Tag, '--repo', $repository,
        '--pattern', $LocalFile.Name, '--dir', $verifyDirectory)
    $download = Get-Item -LiteralPath (Join-Path $verifyDirectory $LocalFile.Name)
    if ($download.Length -ne $LocalFile.Length -or
            (Get-FileHash -LiteralPath $download.FullName -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected) {
        throw "Downloaded asset differs: $($LocalFile.Name)."
    }
}

function Confirm-Assets {
    param($Release, [IO.FileInfo[]]$Files, [string]$Tag, [string]$StageDirectory,
        [switch]$AllowMissing)
    $assets = @($Release.assets)
    $expectedNames = @($Files | ForEach-Object { $_.Name })
    foreach ($asset in $assets) {
        if ($expectedNames -cnotcontains $asset.name) {
            throw 'Release contains an unexpected asset. Inspect it before publishing.'
        }
    }
    foreach ($file in $Files) {
        $matchesByName = @($assets | Where-Object { $_.name -ceq $file.Name })
        if ($matchesByName.Count -eq 0 -and $AllowMissing) { continue }
        if ($matchesByName.Count -ne 1) { throw "Missing or duplicate asset: $($file.Name)." }
        Confirm-Asset $matchesByName[0] $file $Tag $StageDirectory
    }
}

# This script never stages, commits, pushes, tags locally, or reads signing secrets.
if (Invoke-Git @('status', '--porcelain')) {
    throw 'Working tree is not clean. Review, commit, and push the source before publishing.'
}
$origin = Invoke-Git @('remote', 'get-url', 'origin')
if ($origin -notmatch '^(https://github\.com/yyf7804/NoP(?:\.git)?|git@github\.com:yyf7804/NoP(?:\.git)?)$') {
    throw 'Origin must be yyf7804/NoP. Refusing to publish to another repository.'
}
$commit = Invoke-Git @('rev-parse', 'HEAD')
if ($commit -notmatch '^[0-9a-f]{40}$') { throw 'Cannot determine the source commit.' }
$remoteCommit = Invoke-Gh @('api', "repos/$repository/commits/$commit", '--jq', '.sha')
if ($remoteCommit -ne $commit) { throw 'Source commit is not available on GitHub. Push it first.' }

$gradle = [IO.File]::ReadAllText((Join-Path $projectRoot 'app\build.gradle'))
if ($gradle -notmatch '(?m)^\s*versionCode\s+(\d+)\s*$') { throw 'Cannot read versionCode.' }
$versionCode = [int]$Matches[1]
if ($gradle -notmatch '(?m)^\s*versionName\s+["'']([0-9]+\.[0-9]+\.[0-9]+)["'']\s*$') {
    throw 'Stable versionName must use X.Y.Z.'
}
$versionName = $Matches[1]
if ($gradle -notmatch '(?m)^\s*minSdk\s+(\d+)\s*$') { throw 'Cannot read minSdk.' }
$minSdk = [int]$Matches[1]
if ($minSdk -le 0) { throw 'minSdk must be a positive integer.' }
$tag = "v$versionName"
# Keep the exact asset names of published versions on an identical retry.
$assetName = if ($versionCode -le 33) { "NoP-$versionName-debug.apk" } else { "NoP-$versionName-release.apk" }
$apk = Get-Item -LiteralPath $ApkPath -ErrorAction Stop
if ($apk.PSIsContainer -or $apk.Extension -ne '.apk') { throw 'ApkPath must name an APK file.' }
if ($apk.Length -le 0 -or $apk.Length -gt (50L * 1024 * 1024)) {
    throw 'APK size must be greater than zero and at most 50 MiB for the in-app updater.'
}
$notesFile = Get-Item -LiteralPath $NotesPath -ErrorAction Stop
$notes = Normalize-Notes ([IO.File]::ReadAllText($notesFile.FullName))
if (-not $notes) { throw 'Release notes must not be empty.' }
if ($notes.Length -gt 4000) { throw 'Release notes must not exceed 4000 characters for the in-app updater.' }

$aapt = Find-BuildTool $AaptPath 'aapt'
$signer = Find-BuildTool $ApksignerPath 'apksigner'
$badging = Invoke-Native $aapt @('dump', 'badging', $apk.FullName)
if ($badging.ExitCode -ne 0 -or
        $badging.Text -notmatch "(?m)^package: name='dev\.nop\.hongguolsp' versionCode='$versionCode' versionName='$([regex]::Escape($versionName))'(?: |$)" -or
        $badging.Text -notmatch "(?m)^sdkVersion:'$minSdk'\s*$") {
    throw 'APK package, version, or minimum SDK does not match the source.'
}
$signature = Invoke-Native $signer @('verify', '--verbose', '--print-certs', $apk.FullName)
# Build Tools 37 labels the v2 certificate "V2 Signer:" instead of "Signer #1".
$signers = @([regex]::Matches($signature.Text,
    '(?m)^(?:Signer #1|V2 Signer:) certificate SHA-256 digest:\s*([a-fA-F0-9]{64})\s*$'))
if ($signature.ExitCode -ne 0 -or $signature.Text -notmatch '(?m)^Number of signers: 1\r?$' -or
        $signers.Count -ne 1 -or
        $signers[0].Groups[1].Value.ToLowerInvariant() -ne $ExpectedSignerSha256.ToLowerInvariant()) {
    throw 'APK signature verification failed or signer differs from the pinned NoP signer. Do not regenerate a key.'
}

$stageDirectory = Join-Path ([IO.Path]::GetTempPath()) ('NoP-release-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stageDirectory | Out-Null
try {
    $stagedApk = Join-Path $stageDirectory $assetName
    Copy-Item -LiteralPath $apk.FullName -Destination $stagedApk
    $apkSha256 = (Get-FileHash -LiteralPath $stagedApk -Algorithm SHA256).Hash.ToLowerInvariant()
    $manifest = [ordered]@{
        schemaVersion = 1
        versionCode = $versionCode
        versionName = $versionName
        minSdk = $minSdk
        apkUrl = "https://github.com/$repository/releases/download/$tag/$assetName"
        sha256 = $apkSha256
        size = (Get-Item -LiteralPath $stagedApk).Length
        notes = $notes
    }
    $updateFile = Join-Path $stageDirectory 'update.json'
    $json = ($manifest | ConvertTo-Json -Depth 5).Replace("`r`n", "`n") + "`n"
    [IO.File]::WriteAllText($updateFile, $json, $utf8)
    $sumsFile = Join-Path $stageDirectory 'SHA256SUMS.txt'
    $updateSha256 = (Get-FileHash -LiteralPath $updateFile -Algorithm SHA256).Hash.ToLowerInvariant()
    [IO.File]::WriteAllText($sumsFile,
        "$apkSha256  $assetName`n$updateSha256  update.json`n", $utf8)
    $stagedNotes = Join-Path $stageDirectory 'release-notes.md'
    [IO.File]::WriteAllText($stagedNotes, $notes + "`n", $utf8)
    $files = @($stagedApk, $updateFile, $sumsFile | ForEach-Object { Get-Item -LiteralPath $_ })

    $release = Get-Release $tag -AllowMissing
    if ($null -eq $release -or $release.isDraft) {
        Confirm-ReleaseVersionSequence $versionName $versionCode $VersionIncrement
    }
    if ($null -eq $release) {
        $null = Invoke-Gh @('release', 'create', $tag, '--repo', $repository, '--draft',
            '--target', $commit, '--title', "NoP $versionName", '--notes-file', $stagedNotes)
        $release = Get-Release $tag
    }
    Confirm-SourceTarget $release $commit $tag
    if ((Normalize-Notes ([string]$release.body)) -cne $notes) {
        throw 'Existing release notes differ. Increase the version or resolve the draft; published versions are immutable.'
    }
    if (-not $release.isDraft) {
        Confirm-Assets $release $files $tag $stageDirectory
        [pscustomobject]@{ Status = 'already-published'; Tag = $tag; Commit = $commit; Url = $release.url }
        return
    }

    # Resume an identical partial draft without --clobber, deletion, or public replacement.
    Confirm-Assets $release $files $tag $stageDirectory -AllowMissing
    foreach ($file in $files) {
        if (@($release.assets | Where-Object { $_.name -ceq $file.Name }).Count -eq 0) {
            $null = Invoke-Gh @('release', 'upload', $tag, $file.FullName, '--repo', $repository)
        }
    }
    $release = Get-Release $tag
    Confirm-SourceTarget $release $commit $tag
    Confirm-Assets $release $files $tag $stageDirectory
    # Recheck after asset upload in case another stable version was published meanwhile.
    Confirm-ReleaseVersionSequence $versionName $versionCode $VersionIncrement
    $null = Invoke-Gh @('release', 'edit', $tag, '--repo', $repository,
        '--draft=false', '--prerelease=false', '--latest')
    $release = Get-Release $tag
    if ($release.isDraft -or $release.isPrerelease) { throw 'Release is not publicly stable.' }
    Confirm-SourceTarget $release $commit $tag
    Confirm-Assets $release $files $tag $stageDirectory
    [pscustomobject]@{ Status = 'published'; Tag = $tag; Commit = $commit; Url = $release.url }
} finally {
    # Native PowerShell only; verify the resolved target before recursive cleanup.
    $resolvedStage = (Resolve-Path -LiteralPath $stageDirectory).Path
    $tempRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\', '/')
    if (-not $resolvedStage.StartsWith($tempRoot + [IO.Path]::DirectorySeparatorChar,
            [StringComparison]::OrdinalIgnoreCase) -or
            (Split-Path -Leaf $resolvedStage) -notmatch '^NoP-release-[a-f0-9]{32}$') {
        throw 'Refusing cleanup outside the exact release staging directory.'
    }
    Remove-Item -LiteralPath $resolvedStage -Recurse -Force
}
