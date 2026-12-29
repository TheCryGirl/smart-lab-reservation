param([switch]$Baseline)
$ErrorActionPreference='Stop'
$homeDir=Split-Path -Parent $PSScriptRoot
. "$PSScriptRoot/database.ps1"
if (Test-LabPort 18086) {throw 'Port 18086 already in use. Verify the running site before restarting.'}
$env:LAB_OPTIMIZED=(!$Baseline).ToString().ToLowerInvariant()
$target=Join-Path $homeDir 'backend/target'
if (!(Test-Path -LiteralPath "$target/lab-1.0.0.jar" -PathType Leaf)) {
    $target=Join-Path $homeDir 'demo'
}
if (!(Test-Path "$target/lab-1.0.0.jar")) {throw 'Run deploy/build.ps1 before starting the demo.'}
Write-Host 'Wait for LAB_READY and visit http://127.0.0.1:18086/  (Ctrl+C to stop)'
Push-Location $target
try {
    java.exe "-Dfile.encoding=UTF-8" "-Dlab.ai.file=$homeDir\backend\config\assistant.properties" -Xmx1g -jar lab-1.0.0.jar
} finally { Pop-Location; $env:LAB_DB_PASSWORD=$null }
