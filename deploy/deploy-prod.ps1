# Builds the WAR and deploys it to the production master (see "Updating the application" in
# MasterConfig.md). Uses SSH key access only; no passwords or secrets are involved.
#
#   powershell -ExecutionPolicy Bypass -File deploy\deploy-prod.ps1
#   powershell -ExecutionPolicy Bypass -File deploy\deploy-prod.ps1 -SkipBuild
#   powershell -ExecutionPolicy Bypass -File deploy\deploy-prod.ps1 -SkipBuild -PublishWar false
#
# Usually run through Maven instead: mvnw clean deploy -Pprod (the prod profile in pom.xml runs
# this script with -SkipBuild in the deploy phase, after the tests and the build). Adding the
# skip-publish-war profile (-Pprod,skip-publish-war) passes -PublishWar false.
#
# -PublishWar false still uploads and installs the new WAR (the website is part of it) but leaves the
# website's download (/temp/jukeanator-engine-*.war, linked from download.html) as it was: for
# changes to the static website only, where the downloadable application has not changed.
#
# -SshHost (or the JUKEANATOR_DEPLOY_HOST environment variable) names the server's entry in
# %USERPROFILE%\.ssh\config; the default is jukeanator-prod. -SkipBuild deploys the WAR already in
# target\ (without bumping the UI version; a build first runs deploy\bump-ui-version.ps1, which adds
# 1 to the build number in static/app/js/version.js). The server-side steps (checksum, database backup, switch, restart, automatic rollback,
# and publishing the WAR as the website download under /temp/) are in deploy\jukeanator-deploy.sh,
# which is uploaded with the WAR on every run.
param(
  [string]$SshHost = $(if ($env:JUKEANATOR_DEPLOY_HOST) { $env:JUKEANATOR_DEPLOY_HOST } else { 'jukeanator-prod' }),
  [switch]$SkipBuild,
  # A string rather than a switch, so Maven can always pass it (true or false) from a property.
  [ValidateSet('true', 'false')]
  [string]$PublishWar = 'true'
)

$ErrorActionPreference = 'Stop'
$projectDir = Split-Path -Parent $PSScriptRoot
Set-Location $projectDir

function Invoke-Native([string]$what, [scriptblock]$command) {
  & $command
  if ($LASTEXITCODE -ne 0) { throw "$what failed (exit code $LASTEXITCODE)" }
}

# Keepalives make a dropped connection fail within about a minute instead of hanging, and keep
# idle NAT mappings on the home router open during the long WAR upload.
$sshOptions = @('-o', 'BatchMode=yes', '-o', 'ServerAliveInterval=15', '-o', 'ServerAliveCountMax=4')

# Uploads a file, retrying when the connection drops part-way ("Couldn't send packet: Broken pipe",
# exit code 255). A partial upload is harmless: the next attempt overwrites it, and the server
# checks the WAR's SHA-256 before installing it.
function Copy-ToServer([string]$what, [string]$source, [string]$target, [int]$attempts = 3) {
  for ($i = 1; $i -le $attempts; $i++) {
    & scp -q @sshOptions $source "${SshHost}:$target"
    if ($LASTEXITCODE -eq 0) { return }
    if ($i -lt $attempts) {
      Write-Host "$what failed (exit code $LASTEXITCODE), attempt $i of $attempts; retrying in 10 seconds..."
      Start-Sleep -Seconds 10
    }
  }
  throw "$what failed after $attempts attempts (exit code $LASTEXITCODE)"
}

if (-not $SkipBuild) {
  # Every production build gets a new UI version (My Account's "Help (version)"). With -SkipBuild
  # the Maven prod profile has already bumped it, or the WAR in target\ is redeployed as built.
  Invoke-Native 'UI version bump' { & powershell -NoProfile -ExecutionPolicy Bypass -File deploy\bump-ui-version.ps1 }
  Write-Host 'Building the WAR (tests skipped)...'
  Invoke-Native 'Build' { & .\mvnw.cmd -q -DskipTests package }
}

$war = Get-ChildItem -Path target -Filter *.war | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $war) { throw 'No WAR found in target\; build first or drop -SkipBuild' }
$hash = (Get-FileHash -Path $war.FullName -Algorithm SHA256).Hash.ToLower()
Write-Host ("Deploying {0} ({1:N1} MB, built {2}) to {3}" -f $war.Name, ($war.Length / 1MB), $war.LastWriteTime, $SshHost)

Write-Host 'Uploading...'
Copy-ToServer 'Upload' $war.FullName '/opt/jukeanator/jukeanator-engine.war.new'
Copy-ToServer 'Upload of the deploy script' 'deploy\jukeanator-deploy.sh' '/opt/jukeanator/jukeanator-deploy.sh'

# The script may have Windows line endings after a git checkout; strip them before running it.
# The second argument is the file name the website's Download page links to; the server publishes
# the new version under it in /var/lib/jukeanator/downloads/temp once it is running. With
# -PublishWar false it is --skip-publish-war instead, and the download is left alone.
if ($PublishWar -eq 'true') {
  $downloadArg = $war.Name
} else {
  $downloadArg = '--skip-publish-war'
  Write-Host 'The WAR will be installed but not published to the website download folder (-PublishWar false).'
}
Invoke-Native 'Deploy' { ssh @sshOptions $SshHost "sed -i 's/\r`$//' /opt/jukeanator/jukeanator-deploy.sh && bash /opt/jukeanator/jukeanator-deploy.sh $hash $downloadArg" }
Write-Host 'Done.'
