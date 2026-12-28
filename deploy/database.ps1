# Only an isolated MySQL, never the Windows service.
$ErrorActionPreference='Stop'
$instance=Join-Path (Split-Path -Parent $PSScriptRoot) '.local'
$datadir=Join-Path $instance 'db'
$secret=Join-Path $instance 'mysql.local'
$port=33186
$machine='127.0.0.1'
$client=(Get-Command mysql.exe).Source
$server=(Get-Command mysqld.exe).Source
$mysqlBase=Split-Path -Parent (Split-Path -Parent $server)
$clientArgs=@('--no-defaults','--protocol=TCP','--host=127.0.0.1','--port=33186','--batch','--skip-column-names')
function Test-LabPort([int]$number) {
    $sock=[Net.Sockets.TcpClient]::new()
    try { return ($sock.ConnectAsync('127.0.0.1',$number).Wait(400) -and $sock.Connected) }
    catch { return $false } finally { $sock.Dispose() }
}
New-Item -ItemType Directory -Path $instance -Force | Out-Null
$first=!(Test-Path -LiteralPath $datadir)
if ($first) {
    if (Test-LabPort $port) {throw 'Port 33186 is busy. No changes made.'}
    $secretValue=[guid]::NewGuid().ToString('N')+[guid]::NewGuid().ToString('N')
    [IO.File]::WriteAllText($secret,$secretValue)
    & $server --no-defaults "--basedir=$mysqlBase" "--datadir=$datadir" --initialize-insecure "--log-error=$instance\db-init.log"
    if ($LASTEXITCODE -ne 0){throw 'MySQL initialization failed, check .local/db-init.log'}
}
if (!(Test-Path -LiteralPath $secret)) {throw 'Unrecognized MySQL data directory'}
$credentials=[IO.File]::ReadAllText($secret)
if ($credentials -notmatch '^[a-f0-9]{64}$'){throw 'Check .local/mysql.local'}
$adminPwd=$credentials.Substring(0,32)
$env:LAB_DB_PASSWORD=$credentials.Substring(32)
if (!(Test-LabPort $port)) {
    $mysqlArgs=@('--no-defaults',('--basedir="'+$mysqlBase+'"'),'--datadir=./db','--bind-address=127.0.0.1','--port=33186','--mysqlx=0','--skip-log-bin','--character-set-server=utf8mb4','--default-time-zone=+08:00','--log-error=mysqld.log','--pid-file=mysql.pid')
    $proc=Start-Process -FilePath $server -ArgumentList $mysqlArgs -WorkingDirectory $instance -WindowStyle Hidden -PassThru -RedirectStandardError "$instance/mysql-start.log"
    for ($i=0; $i -lt 90; $i++) {if (Test-LabPort $port){break};if ($proc.HasExited){throw 'Check .local/db/mysqld.log'}; Start-Sleep -Milliseconds 400}
    if (!(Test-LabPort $port)){throw 'MySQL timeout'}
}
$serverUUID=([IO.File]::ReadAllText("$datadir/auto.cnf") -split "server-uuid=")[1].Trim()
$previous=$env:MYSQL_PWD
try {
    if (!(Test-Path -LiteralPath "$instance/ready")) {
        $env:MYSQL_PWD=''
        $expected=$serverUUID
        $actual=& $client @clientArgs -uroot --raw -e "SELECT @@server_uuid"
        if ($LASTEXITCODE -ne 0 -or $actual.TrimEnd('\','/') -ne $expected){throw 'Unexpected MySQL server'}
        "ALTER USER 'root'@'localhost' IDENTIFIED BY '$adminPwd'; CREATE DATABASE labdb CHARACTER SET utf8mb4; CREATE USER 'lab'@'127.0.0.1' IDENTIFIED BY '$env:LAB_DB_PASSWORD'; GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,REFERENCES,INDEX ON labdb.* TO 'lab'@'127.0.0.1';" | & $client @clientArgs -uroot
        if ($LASTEXITCODE -ne 0) {throw 'Could not initialize labdb'}
    }
    $env:MYSQL_PWD=$env:LAB_DB_PASSWORD
    $check=& $client @clientArgs -ulab --raw labdb -e "SELECT @@server_uuid"
    if ($LASTEXITCODE -ne 0 -or $check -ne $serverUUID){throw 'Unexpected database instance'}
    [IO.File]::WriteAllText("$instance/ready","ok")
    Write-Host 'Isolated labdb ready on 127.0.0.1:33186'
} finally { $env:MYSQL_PWD=$previous; $adminPwd=$null; $credentials=$null; $secretValue=$null }
