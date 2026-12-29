#Requires -Version 5.1

function Read-NoPVersion {
    param([Parameter(Mandatory = $true)][string]$VersionName)
    if ($VersionName -notmatch '^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$') {
        throw 'Stable versionName must use canonical X.Y.Z.'
    }
    $parts = @($VersionName.Split('.') | ForEach-Object {
        $number = 0
        if (-not [int]::TryParse($_, [ref]$number)) {
            throw 'A version component exceeds the supported integer range.'
        }
        $number
    })
    return [pscustomobject]@{ Major = $parts[0]; Minor = $parts[1]; Patch = $parts[2] }
}

function Read-NoPGradleVersion {
    param([Parameter(Mandatory = $true)][string]$GradleText)
    if ($GradleText -notmatch '(?m)^\s*versionCode\s+(\d+)\s*$') {
        throw 'Cannot read the published versionCode.'
    }
    $code = 0
    if (-not [int]::TryParse($Matches[1], [ref]$code) -or $code -le 0) {
        throw 'Published versionCode must be a positive integer.'
    }
    if ($GradleText -notmatch '(?m)^\s*versionName\s+["'']([0-9]+\.[0-9]+\.[0-9]+)["'']\s*$') {
        throw 'Cannot read the published stable versionName.'
    }
    $name = $Matches[1]
    $null = Read-NoPVersion $name
    return [pscustomobject]@{ Name = $name; Code = $code }
}

function Confirm-NoPVersionSequence {
    param(
        [Parameter(Mandatory = $true)][string]$VersionName,
        [Parameter(Mandatory = $true)][int]$VersionCode,
        [string]$PreviousVersionName,
        [int]$PreviousVersionCode,
        [ValidateSet('Patch', 'Minor', 'Major')][string]$Increment = 'Patch'
    )
    $null = Read-NoPVersion $VersionName
    if ($VersionCode -le 0) { throw 'versionCode must be positive.' }
    if (-not $PreviousVersionName) {
        if ($VersionName -ne '1.0.0') { throw 'The first stable version must be 1.0.0.' }
        return
    }
    $previous = Read-NoPVersion $PreviousVersionName
    if ($PreviousVersionCode -le 0 -or $PreviousVersionCode -eq [int]::MaxValue) {
        throw 'The published versionCode cannot be incremented safely.'
    }
    $major = $previous.Major
    $minor = $previous.Minor
    $patch = $previous.Patch
    switch ($Increment) {
        'Major' {
            if ($major -eq [int]::MaxValue) { throw 'The major version cannot be incremented safely.' }
            $major++
            $minor = 0
            $patch = 0
        }
        'Minor' {
            if ($minor -eq [int]::MaxValue) { throw 'The minor version cannot be incremented safely.' }
            $minor++
            $patch = 0
        }
        'Patch' {
            if ($patch -eq [int]::MaxValue) { throw 'The patch version cannot be incremented safely.' }
            $patch++
        }
    }
    $expectedName = "$major.$minor.$patch"
    $expectedCode = $PreviousVersionCode + 1
    if ($VersionName -cne $expectedName -or $VersionCode -ne $expectedCode) {
        throw "Version sequence must advance from $PreviousVersionName to $expectedName with versionCode $expectedCode. Versions must not be skipped."
    }
}
