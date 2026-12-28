# Stop ONLY this project's private instance after all application windows have stopped.
$ErrorActionPreference='Stop'
$homeDir=Split-Path -Parent $PSScriptRoot
$instance=Join-Path $homeDir '.local'
$uuidPath=Join-Path $instance 'db/auto.cnf'
$passPath=Join-Path $instance 'mysql.local'
if (!(Test-Path $uuidPath) -or !(Test-Path $passPath)) {throw 'Local project not initialized'}
$expected=([IO.File]::ReadAllText($uuidPath) -split 'server-uuid=')[1].Trim()
$previous=$env:MYSQL_PWD
try {
    foreach($port in @(18086,18087)) {
        $sock=[Net.Sockets.TcpClient]::new()
        try {$connect=$sock.ConnectAsync('127.0.0.1',$port).Wait(350)} catch {$connect=$false} finally {$sock.Dispose()}
        if ($connect) {throw 'Stop the application with Ctrl+C first.'}
    }
    $env:MYSQL_PWD=([IO.File]::ReadAllText($passPath)).Substring(0,32)
    $opts=@('--no-defaults','--protocol=TCP','--host=127.0.0.1','--port=33186','--user=root')
    $found=& mysql.exe @opts --batch --skip-column-names -e 'SELECT @@server_uuid'
    if ($LASTEXITCODE -or !$found -or $found -ne $expected) {throw 'Unexpected instance. Nothing stopped.'}
    & mysqladmin.exe @opts shutdown
    if ($LASTEXITCODE) {throw 'Failed to shut down the lab project instance'}
    Write-Host 'Local lab database stopped.'
} finally {$env:MYSQL_PWD=$previous}
