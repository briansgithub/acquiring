<#
.SYNOPSIS
    One command to release an updated song catalog (and the Aural example
    bundle, and PWA chunks) to GitHub. See docs/catalog-release.md.

.DESCRIPTION
    Runs, in order: preflight, research-DB backup, Hooktheory sync, export,
    validation + diff against the published catalog, manifest, Aural rebuild,
    PWA chunking, confirmation, publish (fixed-path releases first, then the
    v1.0.0-data channel), live verification and a report.

    All work happens under -ReleaseRoot (default on machine1:
    H:\Desktop\projects\machine1\acquiring-release), never in the Syncthing
    mirror this script may be started from:
        repo\             run-only clone, checked out at origin/main each run
        acquiring_data\   the data root used for the release (seeded by -Setup)
        out\<runId>\      build artifacts
        release.config.json, release.secrets.json, logs\

      .\Release-Catalog.ps1 -Setup             # first time: clone, seed data, write config
      .\Release-Catalog.ps1 -DryRun            # build + validate everything, upload nothing
      .\Release-Catalog.ps1                    # full release; asks before publishing
      .\Release-Catalog.ps1 -Resume            # continue a stopped run from its failed stage
      .\Release-Catalog.ps1 -Resume -Yes       # ...and publish without asking
      .\Release-Catalog.ps1 -Detach            # run in the background (survives SSH); stops at the confirm step
      .\Release-Catalog.ps1 -Rollback catalog-20261218-ab12cd34ef56
#>
[CmdletBinding()]
param(
    [switch]$Setup,
    [switch]$ReseedData,
    [switch]$DryRun,
    [switch]$Resume,
    [switch]$Yes,
    [switch]$SkipSync,
    [switch]$Force,
    [switch]$AllowShrink,
    [string]$Rollback,
    [switch]$Detach,
    [string]$ReleaseRoot,
    [string]$Ref = 'origin/main',
    [switch]$DetachedChild
)

$ErrorActionPreference = 'Stop'
$RepoUrl = 'https://github.com/briansgithub/acquiring.git'
$SourceRepo = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path

function Get-DefaultReleaseRoot {
    if ($env:ACQUIRING_RELEASE_ROOT) { return $env:ACQUIRING_RELEASE_ROOT }
    if (Test-Path 'H:\Desktop\projects\machine1') { return 'H:\Desktop\projects\machine1\acquiring-release' }
    return (Join-Path $env:USERPROFILE 'acquiring-release')
}

function Test-InsideSyncedFolder([string]$Path) {
    $dir = [System.IO.Path]::GetFullPath($Path)
    while ($dir) {
        if (Test-Path (Join-Path $dir '.stfolder')) { return $dir }
        $parent = Split-Path $dir -Parent
        if ($parent -eq $dir) { break }
        $dir = $parent
    }
    return $null
}

function Invoke-Checked([string]$Exe, [string[]]$Arguments) {
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Exe $($Arguments -join ' ') failed with exit code $LASTEXITCODE" }
}

function Write-JsonFile([string]$Path, $Value) {
    $json = $Value | ConvertTo-Json -Depth 6
    [System.IO.File]::WriteAllText($Path, $json + [Environment]::NewLine, (New-Object System.Text.UTF8Encoding $false))
}

function Update-NodeModules([string]$Repo, [string]$Root) {
    $lock = Join-Path $Repo 'package-lock.json'
    $hashFile = Join-Path $Root '.npm-lock-hash'
    $hash = (Get-FileHash $lock -Algorithm SHA256).Hash
    $previous = if (Test-Path $hashFile) { (Get-Content $hashFile -Raw).Trim() } else { '' }
    if ($hash -ne $previous -or -not (Test-Path (Join-Path $Repo 'node_modules'))) {
        Write-Host 'Installing Node dependencies (package-lock.json changed)...' -ForegroundColor Cyan
        Push-Location $Repo
        try { Invoke-Checked 'npm' @('ci', '--no-audit', '--no-fund') } finally { Pop-Location }
        Set-Content -Path $hashFile -Value $hash -Encoding ascii
    }
}

if (-not $ReleaseRoot) { $ReleaseRoot = Get-DefaultReleaseRoot }
$ReleaseRoot = [System.IO.Path]::GetFullPath($ReleaseRoot)
$synced = Test-InsideSyncedFolder $ReleaseRoot
if ($synced) { throw "ReleaseRoot $ReleaseRoot is inside the Syncthing folder $synced. Choose a local path (the mirror is receive-only)." }
if ($ReleaseRoot.StartsWith($SourceRepo, [StringComparison]::OrdinalIgnoreCase)) { throw "ReleaseRoot must be outside the repository this script was started from ($SourceRepo)." }

$RunRepo = Join-Path $ReleaseRoot 'repo'
$DataRoot = Join-Path $ReleaseRoot 'acquiring_data'
$ConfigFile = Join-Path $ReleaseRoot 'release.config.json'
$SecretsFile = Join-Path $ReleaseRoot 'release.secrets.json'
$LogDir = Join-Path $ReleaseRoot 'logs'

# ------------------------------------------------------------------ setup
if ($Setup) {
    New-Item -ItemType Directory -Force -Path $ReleaseRoot, $LogDir | Out-Null

    if (-not (Test-Path (Join-Path $RunRepo '.git'))) {
        Write-Host "Cloning $RepoUrl -> $RunRepo" -ForegroundColor Cyan
        Invoke-Checked 'git' @('clone', '--quiet', $RepoUrl, $RunRepo)
    }

    $existingDb = Join-Path $DataRoot 'catalog\hooktheory_catalog.db'
    if ((Test-Path $existingDb) -and -not $ReseedData) {
        Write-Host "Data root already seeded ($DataRoot); keeping it. Use -ReseedData to replace it from the mirror." -ForegroundColor DarkGray
    } else {
        $sourceData = Join-Path $SourceRepo 'acquiring_data'
        if (-not (Test-Path (Join-Path $sourceData 'catalog\hooktheory_catalog.db'))) { throw "No catalog to seed from at $sourceData" }
        if (Test-Path $DataRoot) {
            $backup = "$DataRoot.bak-$(Get-Date -Format yyyyMMdd-HHmmss)"
            Write-Host "Moving the existing data root aside to $backup" -ForegroundColor Yellow
            Move-Item $DataRoot $backup
        }
        Write-Host "Seeding $DataRoot from $sourceData (local copy, tens of GB; this takes a while)..." -ForegroundColor Cyan
        & robocopy $sourceData $DataRoot /E /R:1 /W:1 /XJ /MT:16 /NFL /NDL /NP /XF '*.partial-*' | Out-Host
        if ($LASTEXITCODE -ge 8) { throw "robocopy failed with exit code $LASTEXITCODE" }
    }

    if (-not (Test-Path $ConfigFile)) {
        $alert = Join-Path (Split-Path $SourceRepo -Parent) 'system-scripts\shared\notify\agent-alert.ps1'
        Write-JsonFile $ConfigFile ([ordered]@{
            repo                 = 'briansgithub/acquiring'
            channelTag           = 'v1.0.0-data'
            hooktheoryAuthorized = $true
            python               = 'python'
            blockedSsids         = @('wifi spot')
            alertScript          = $(if (Test-Path $alert) { $alert } else { $null })
            pwa                  = [ordered]@{ host = $null }
        })
        Write-Host "Wrote $ConfigFile" -ForegroundColor Green
    }
    if (-not (Test-Path $SecretsFile)) {
        Write-JsonFile $SecretsFile ([ordered]@{ githubToken = '' })
        & icacls $SecretsFile /inheritance:r /grant:r "$($env:USERNAME):F" | Out-Null
        Write-Host "Wrote $SecretsFile (readable only by $env:USERNAME). Put a fine-grained GitHub token with Contents read/write on briansgithub/acquiring in githubToken." -ForegroundColor Yellow
    }

    Update-NodeModules $RunRepo $ReleaseRoot
    Write-Host ''
    Write-Host 'Setup complete. Next: .\Release-Catalog.ps1 -DryRun' -ForegroundColor Green
    exit 0
}

if (-not (Test-Path (Join-Path $RunRepo '.git'))) { throw "No run checkout at $RunRepo. Run .\Release-Catalog.ps1 -Setup first." }
if (-not (Test-Path $DataRoot)) { throw "No data root at $DataRoot. Run .\Release-Catalog.ps1 -Setup first." }

# --------------------------------------------------------------- detach
$forward = @()
if ($DryRun)      { $forward += '-DryRun' }
if ($Resume)      { $forward += '-Resume' }
if ($Yes)         { $forward += '-Yes' }
if ($SkipSync)    { $forward += '-SkipSync' }
if ($Force)       { $forward += '-Force' }
if ($AllowShrink) { $forward += '-AllowShrink' }
if ($Rollback)    { $forward += @('-Rollback', $Rollback) }
$forward += @('-ReleaseRoot', "`"$ReleaseRoot`"", '-Ref', $Ref)

if ($Detach) {
    $taskName = 'AcquiringCatalogRelease'
    $arguments = "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" $($forward -join ' ') -DetachedChild"
    $action = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument $arguments
    $principal = New-ScheduledTaskPrincipal -UserId $env:USERNAME -LogonType Interactive
    $settings = New-ScheduledTaskSettingsSet -ExecutionTimeLimit (New-TimeSpan -Hours 24) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
    Register-ScheduledTask -TaskName $taskName -Action $action -Principal $principal -Settings $settings -Force | Out-Null
    Start-ScheduledTask -TaskName $taskName
    Write-Host "Started scheduled task $taskName. Follow it with:" -ForegroundColor Green
    Write-Host "  Get-Content (Get-ChildItem '$LogDir' | Sort-Object LastWriteTime | Select-Object -Last 1).FullName -Wait -Tail 30"
    if (-not $Yes -and -not $DryRun -and -not $Rollback) {
        Write-Host 'It stops at the confirm step; review the run SUMMARY.txt, then run .\Release-Catalog.ps1 -Resume -Yes' -ForegroundColor Yellow
    }
    exit 0
}

# ------------------------------------------------------------------ run
New-Item -ItemType Directory -Force -Path $LogDir | Out-Null
$transcript = Join-Path $LogDir "release-$(Get-Date -Format yyyyMMdd-HHmmss).log"
Start-Transcript -Path $transcript | Out-Null
try {
    if (Test-Path $SecretsFile) {
        $secrets = Get-Content $SecretsFile -Raw | ConvertFrom-Json
        if ($secrets.githubToken) { $env:GH_TOKEN = $secrets.githubToken }
    }

    $dirty = git -C $RunRepo status --porcelain
    if ($dirty) { throw "The run checkout $RunRepo has local changes; it must stay pristine. Inspect them before continuing." }
    if (-not $Resume) {
        # A resumed run keeps the code it started with, so stages never mix versions.
        Invoke-Checked 'git' @('-C', $RunRepo, 'fetch', '--quiet', 'origin')
        Invoke-Checked 'git' @('-C', $RunRepo, 'checkout', '--quiet', '--detach', $Ref)
    }
    Write-Host "Code: $(git -C $RunRepo log --oneline -1)" -ForegroundColor DarkGray
    Update-NodeModules $RunRepo $ReleaseRoot

    $env:ACQUIRING_DATA = $DataRoot
    $nodeArgs = @((Join-Path $RunRepo 'tooling\release\release-catalog.mjs'), '--config', $ConfigFile, '--release-root', $ReleaseRoot)
    if ($DryRun)      { $nodeArgs += '--dry-run' }
    if ($Resume)      { $nodeArgs += '--resume' }
    if ($Yes)         { $nodeArgs += '--yes' }
    if ($SkipSync)    { $nodeArgs += '--skip-sync' }
    if ($Force)       { $nodeArgs += '--force' }
    if ($AllowShrink) { $nodeArgs += '--allow-shrink' }
    if ($Rollback)    { $nodeArgs += @('--rollback', $Rollback) }

    if ($DetachedChild) {
        # No console to watch: route node's output into the transcript.
        $ErrorActionPreference = 'Continue'
        & node @nodeArgs 2>&1 | ForEach-Object { "$_" } | Out-Host
    } else {
        & node @nodeArgs
    }
    $code = $LASTEXITCODE
} finally {
    Stop-Transcript | Out-Null
}
exit $code
