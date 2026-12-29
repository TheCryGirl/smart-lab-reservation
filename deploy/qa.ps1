# Dedicated schema for interactive and functional testing, separate from performance runs.
$ErrorActionPreference='Stop'
. "$PSScriptRoot/database.ps1"
$previous=$env:MYSQL_PWD
try {
    $env:MYSQL_PWD=([IO.File]::ReadAllText($secret)).Substring(0,32)
    "CREATE DATABASE IF NOT EXISTS labqa CHARACTER SET utf8mb4; GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,REFERENCES,INDEX ON labqa.* TO 'lab'@'127.0.0.1';" | & $client @clientArgs -uroot
    if ($LASTEXITCODE) {throw 'Could not initialize labqa'}
} finally {$env:MYSQL_PWD=$previous}
$env:SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:33186/labqa?connectionTimeZone=Asia/Shanghai&characterEncoding=UTF-8&allowPublicKeyRetrieval=true&sslMode=DISABLED'
$env:SERVER_PORT='18087'
$env:LAB_OPTIMIZED='true'
$homeDir=Split-Path -Parent $PSScriptRoot
$jar=Join-Path $homeDir 'backend/target/lab-1.0.0.jar'
if (!(Test-Path -LiteralPath $jar -PathType Leaf)) {
    $jar=Join-Path $homeDir 'demo/lab-1.0.0.jar'
}
if (!(Test-Path $jar)) {throw 'Build the jar first'}
if (Test-LabPort 18087) {throw 'Port 18087 is busy'}
Copy-Item -LiteralPath $jar -Destination "$instance/qa.jar"
Push-Location $homeDir
try {
    java.exe "-Dfile.encoding=UTF-8" "-Dlab.ai.file=$homeDir\backend\config\assistant.properties" -Xmx512m -jar .local/qa.jar "--spring.web.resources.static-locations=file:./frontend/dist/,classpath:/static/"
} finally { Pop-Location; $env:LAB_DB_PASSWORD=$null }
