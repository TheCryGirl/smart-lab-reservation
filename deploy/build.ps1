param([switch]$BackendOnly,[switch]$Fast)
$ErrorActionPreference='Stop'
$homeDir=Split-Path -Parent $PSScriptRoot
Push-Location $homeDir
try {
    if (!$BackendOnly) {
        Set-Location "$homeDir/frontend"
        npm.cmd ci --no-audit --no-fund
        if ($LASTEXITCODE) {throw 'npm ci failed'}
        npm.cmd run build
        if ($LASTEXITCODE) {throw 'Frontend build failed'}
    }
    Set-Location "$homeDir/backend"
    $argsMvn=@('-B','-ntp','clean','package')
    if ($Fast) {$argsMvn+='-Dmaven.test.skip=true'}
    mvn.cmd @argsMvn
    if ($LASTEXITCODE) {throw 'Maven failed'}
} finally {Pop-Location}
