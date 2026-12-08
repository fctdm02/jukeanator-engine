# Adds 1 to the build number (the last part of major.minor.patch.build) of the Web/Mobile UI version
# in src/main/resources/static/app/js/version.js, which My Account shows as "Help (version)".
# Run before every production build: deploy\deploy-prod.ps1 calls it before building, and the
# Maven prod profile runs it in the initialize phase (before resources are copied into the WAR).
#
#   powershell -ExecutionPolicy Bypass -File deploy\bump-ui-version.ps1
#
# The file keeps its line endings and is written as UTF-8 without a BOM. Commit it with the
# deployed changes, so the next Codemagic mobile build shows the same version.
$ErrorActionPreference = 'Stop'
$projectDir = Split-Path -Parent $PSScriptRoot
$versionFile = Join-Path $projectDir 'src\main\resources\static\app\js\version.js'

$text = [System.IO.File]::ReadAllText($versionFile)
$pattern = "(JUKEANATOR_UI_VERSION\s*=\s*')(\d+\.\d+\.\d+\.)(\d+)(')"
$match = [regex]::Match($text, $pattern)
if (-not $match.Success) {
  throw "No JUKEANATOR_UI_VERSION = 'major.minor.patch.build' found in $versionFile"
}

$oldVersion = $match.Groups[2].Value + $match.Groups[3].Value
$newVersion = $match.Groups[2].Value + ([int]$match.Groups[3].Value + 1)
$text = $text.Substring(0, $match.Index) + $match.Groups[1].Value + $newVersion + $match.Groups[4].Value +
  $text.Substring($match.Index + $match.Length)
[System.IO.File]::WriteAllText($versionFile, $text, (New-Object System.Text.UTF8Encoding $false))
Write-Host "UI version: $oldVersion -> $newVersion"
