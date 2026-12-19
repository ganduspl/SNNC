param(
    [Parameter(Mandatory=$true, Position=0)]
    [string]$Version,
    [string]$KeyDirectory = "$env:USERPROFILE\Desktop\SNNC-Signing"
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

function Invoke-Checked {
    param([string]$Exe, [string[]]$Arguments)
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Exe failed (exit $LASTEXITCODE). Publishing stopped." }
}

if ($Version -notmatch '^(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})$') {
    throw 'Version must be X.Y.Z (e.g. 1.1.0).'
}
$defaultJdk = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.9.10-hotspot'
if (Test-Path "$defaultJdk\bin\javac.exe") { $env:JAVA_HOME = $defaultJdk }
if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\javac.exe")) {
    throw 'Set JAVA_HOME to your JDK 21 installation first.'
}
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$java = "$env:JAVA_HOME\bin\java.exe"
$javac = "$env:JAVA_HOME\bin\javac.exe"
$javacVersion = ((Invoke-Checked $javac @('-version')) -join ' ')
if ($javacVersion -notmatch '^javac 21(\.|$)') { throw 'JDK 21 is required.' }
$privateKey = Join-Path $KeyDirectory 'private.pem'
$publicKey = Join-Path $KeyDirectory 'public.txt'
if (-not (Test-Path -LiteralPath $privateKey -PathType Leaf) -or -not (Test-Path -LiteralPath $publicKey -PathType Leaf)) {
    throw 'Signing keys not found. Do not copy private.pem into the repo.'
}
$repo = 'ganduspl/SNNC'
$remote = (Invoke-Checked git @('remote','get-url','origin') | Out-String).Trim()
if ($remote -notmatch '^(https://github\.com/|git@github\.com:|ssh://git@github\.com/)ganduspl/SNNC(\.git)?/?$') {
    throw 'Unexpected origin. Expected github.com/ganduspl/SNNC.'
}
$branch = (Invoke-Checked git @('branch','--show-current') | Out-String).Trim()
if ($branch -ne 'main') { throw 'Switch to main first.' }
$dirty = (Invoke-Checked git @('status','--porcelain') | Out-String).Trim()
if ($dirty) { throw 'Commit your reviewed source changes first (including this script). Do not commit any private keys.' }
Invoke-Checked gh @('auth','status','--hostname','github.com')
Invoke-Checked git @('fetch','origin','--tags')
Invoke-Checked git @('merge-base','--is-ancestor','origin/main','HEAD')
$tag = "v$Version"
$existingTag = (Invoke-Checked git @('ls-remote','--tags','origin',"refs/tags/$tag") | Out-String).Trim()
if ($existingTag) { throw "Tag $tag already exists. Choose a new version." }
$latest = (Invoke-Checked gh @('release','view','--repo',$repo,'--json','tagName','--jq','.tagName') | Out-String).Trim()
if ($latest -notmatch '^v(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})$') { throw 'Unexpected latest release tag.' }
if ([version]$Version -le [version]$latest.Substring(1)) { throw "New version must be higher than $latest." }
$old = (Get-Content -LiteralPath VERSION -Raw).Trim()
if ($old -notmatch '^(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})$') { throw 'Invalid current VERSION.' }
if ([version]$Version -lt [version]$old) { throw 'Cannot decrease VERSION.' }
if ((Read-Host "Build, sign, push main and publish $tag to $repo? Type YES") -cne 'YES') { Write-Host 'Cancelled.'; return }

$versionPath = Join-Path $PSScriptRoot 'VERSION'
$oldBytes = [IO.File]::ReadAllBytes($versionPath)
$committed = $false
try {
    [IO.File]::WriteAllText($versionPath, "$Version`n", [Text.Encoding]::ASCII)
    Invoke-Checked '.\gradlew.bat' @('--no-daemon','clean','build')
    New-Item -ItemType Directory -Force dist | Out-Null
    Copy-Item core/build/libs/SNNC-Core.jar dist/ -Force
    Copy-Item updater/build/libs/SNNC-Updater.jar dist/ -Force
    Invoke-Checked $java @('scripts/SignRelease.java',$privateKey,'dist')
    Invoke-Checked $java @('scripts/VerifyRelease.java',$publicKey,'dist')
    $afterBuild = (Invoke-Checked git @('status','--porcelain') | Out-String).Trim()
    if ($afterBuild -and $afterBuild -ne 'M VERSION') { throw 'Unexpected changed files after build. Review git status.' }
    if ($afterBuild) {
        Invoke-Checked git @('commit','--only','-m',"SNNC $Version",'--','VERSION')
    }
    $committed = $true
    Invoke-Checked git @('push','origin','HEAD:main')
    $commit = (Invoke-Checked git @('rev-parse','HEAD') | Out-String).Trim()
    Invoke-Checked gh @('release','create',$tag,'dist/SNNC-Core.jar','dist/SNNC-Updater.jar','dist/manifest.txt','dist/manifest.sig','--repo',$repo,'--target',$commit,'--title',"SNNC $Version",'--notes',"SNNC $Version",'--latest')
    Write-Host "Published $tag. SNNC-Updater will detect it."
} finally {
    if (-not $committed) { [IO.File]::WriteAllBytes($versionPath,$oldBytes) }
}
