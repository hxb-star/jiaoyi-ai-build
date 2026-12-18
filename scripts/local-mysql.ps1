param(
    [ValidateSet("start", "stop", "status")]
    [string]$Action = "start",
    [string]$MySqlHome = "C:\soft\MySQL\mysql-5.7.30-winx64",
    [int]$Port = 3307
)

# Local-only developer helper for the isolated MySQL used by this project.
# It never touches the machine-wide MySQL service on 3306. Data lives under
# <project>/.local/mysql and is git-ignored. No Flyway: versioned SQL files
# under src/main/resources/db/schema are executed in order, idempotently.

$root = Split-Path -Parent $PSScriptRoot
$local = Join-Path $root ".local\mysql"
$data = Join-Path $local "data"
$logs = Join-Path $local "logs"
$pidFile = Join-Path $local "mysqld.pid"
$mysql = Join-Path $MySqlHome "bin\mysql.exe"
$admin = Join-Path $MySqlHome "bin\mysqladmin.exe"
$daemon = Join-Path $MySqlHome "bin\mysqld.exe"

if (-not (Test-Path -LiteralPath $mysql)) {
    throw "MySQL client not found under $MySqlHome. Pass -MySqlHome with your MySQL 5.7+/8.0 installation directory."
}

function Test-DbAlive {
    & $admin "--protocol=TCP" "--host=127.0.0.1" "--port=$Port" "--user=root" ping 2>$null | Out-Null
    return $LASTEXITCODE -eq 0
}

function Invoke-RootSql([string]$Sql) {
    $Sql | & $mysql "--protocol=TCP" "--host=127.0.0.1" "--port=$Port" "--user=root" "--default-character-set=utf8mb4" 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "MySQL root command failed on port $Port" }
}

if ($Action -eq "status") {
    if (Test-DbAlive) {
        Write-Host "MySQL (project-isolated) is running on 127.0.0.1:$Port. Data: $data"
        exit 0
    }
    Write-Host "MySQL (project-isolated) is not running on 127.0.0.1:$Port."
    exit 1
}

if ($Action -eq "stop") {
    if (-not (Test-DbAlive)) {
        Write-Host "MySQL is not running on port $Port."
        exit 0
    }
    & $admin "--protocol=TCP" "--host=127.0.0.1" "--port=$Port" "--user=root" shutdown 2>$null | Out-Null
    for ($i = 0; $i -lt 30; $i++) {
        Start-Sleep -Milliseconds 400
        if (-not (Test-DbAlive)) {
            Write-Host "Stopped project-isolated MySQL on port $Port."
            exit 0
        }
    }
    throw "Timed out waiting for MySQL on port $Port to stop."
}

New-Item -ItemType Directory -Force -Path $local, $logs | Out-Null
if (-not (Test-Path -LiteralPath (Join-Path $data "mysql"))) {
    New-Item -ItemType Directory -Force -Path $data | Out-Null
    Write-Host "Initializing isolated MySQL data directory: $data"
    & $daemon --no-defaults --initialize-insecure "--basedir=$MySqlHome" "--datadir=$data" --console
    if ($LASTEXITCODE -ne 0) { throw "MySQL initialization failed. Check that the data directory is empty and the binaries match." }
}

if (-not (Test-DbAlive)) {
    $daemonArgs = @(
        "--no-defaults",
        "--basedir=$MySqlHome",
        "--datadir=$data",
        "--port=$Port",
        "--bind-address=127.0.0.1",
        "--character-set-server=utf8mb4",
        "--collation-server=utf8mb4_unicode_ci",
        "--default-time-zone=+00:00",
        "--explicit-defaults-for-timestamp=ON",
        "--skip-log-bin",
        "--console"
    )
    $process = Start-Process -FilePath $daemon -ArgumentList $daemonArgs -WindowStyle Hidden `
        -RedirectStandardOutput (Join-Path $logs "mysqld.out.log") `
        -RedirectStandardError (Join-Path $logs "mysqld.err.log") -PassThru
    $process.Id | Set-Content -LiteralPath $pidFile
    Write-Host "Starting isolated MySQL (PID $($process.Id)) on 127.0.0.1:$Port ..."
    $alive = $false
    for ($i = 0; $i -lt 40; $i++) {
        Start-Sleep -Milliseconds 500
        if (Test-DbAlive) { $alive = $true; break }
    }
    if (-not $alive) {
        Write-Host "Last lines of $(Join-Path $logs 'mysqld.err.log'):"
        Get-Content -LiteralPath (Join-Path $logs "mysqld.err.log") -Tail 20
        throw "MySQL failed to start on port $Port."
    }
    Write-Host "MySQL is up. Creating local demo/test databases and app user..."
    Invoke-RootSql @"
CREATE DATABASE IF NOT EXISTS jiaoyi_ai CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS jiaoyi_ai_test CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'jiaoyi'@'127.0.0.1' IDENTIFIED BY 'jiaoyi_local_demo';
CREATE USER IF NOT EXISTS 'jiaoyi'@'localhost' IDENTIFIED BY 'jiaoyi_local_demo';
GRANT ALL PRIVILEGES ON jiaoyi_ai.* TO 'jiaoyi'@'127.0.0.1';
GRANT ALL PRIVILEGES ON jiaoyi_ai_test.* TO 'jiaoyi'@'127.0.0.1';
GRANT ALL PRIVILEGES ON jiaoyi_ai.* TO 'jiaoyi'@'localhost';
GRANT ALL PRIVILEGES ON jiaoyi_ai_test.* TO 'jiaoyi'@'localhost';
FLUSH PRIVILEGES;
"@
} else {
    Write-Host "Reusing project-isolated MySQL already listening on 127.0.0.1:$Port."
}

# Apply plain, versioned SQL scripts. No migration framework is used.
$schemaDir = Join-Path $root "src\main\resources\db\schema"
$scripts = Get-ChildItem -LiteralPath $schemaDir -Filter "V*.sql" | Sort-Object Name
foreach ($db in @("jiaoyi_ai", "jiaoyi_ai_test")) {
    foreach ($script in $scripts) {
        $sourcePath = $script.FullName.Replace("\", "/")
        Invoke-RootSql "USE ``$db``; SOURCE $sourcePath;"
    }
    Write-Host "Applied $($scripts.Count) schema script(s) to $db (plain SQL, no Flyway)."
}

Write-Host "Ready. Local demo DB: jiaoyi_ai | test DB: jiaoyi_ai_test | app user: jiaoyi"
