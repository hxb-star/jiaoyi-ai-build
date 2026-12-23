[CmdletBinding()]
param(
    [ValidateSet("start", "stop", "status")]
    [string]$Action = "start"
)

# 本地演示用 MinIO。官方已停止发布社区 Docker 镜像，因此改用官方 GitHub Release 的
# Windows 二进制并固定版本与 SHA-256；不要把这里的演示凭据用于生产。
$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$localDir = Join-Path $repoRoot ".local"
$dataDir = Join-Path $localDir "minio-data"
$minioExe = Join-Path $localDir "minio.exe"
$mcExe = Join-Path $localDir "mc.exe"
$pidFile = Join-Path $localDir "minio.pid"
$logOut = Join-Path $localDir "minio-out.log"
$logErr = Join-Path $localDir "minio-err.log"
$mcConfigDir = Join-Path $localDir "mc-config"

$minioTag = "RELEASE.2025-09-07T16-13-09Z"
$mcTag = "RELEASE.2025-08-13T08-35-41Z"
$minioUrl = "https://github.com/minio/minio/releases/download/$minioTag/minio.windows-amd64.$minioTag.exe"
$mcUrl = "https://github.com/minio/mc/releases/download/$mcTag/mc.windows-amd64.$mcTag.exe"
$minioSha256 = "af709e6ba68488404e85acdd22a3030d0f5e56a108d4b27d744f18ceb50861b4"
$mcSha256 = "c8db13ebeda31497f354c0e950809db0ae9b2a2a69b8afee68c128c37300c157"

# 演示默认与 application.yml 的 app.attachments.* 默认值一致。
$bucket = "jiaoyi-attachments"
$minioUser = "minioadmin"
$minioPassword = "minioadmin"
$corsOrigins = "http://127.0.0.1:8080,http://localhost:8080,http://127.0.0.1:18080,http://localhost:18080"

function Get-ReleaseBinary {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$Url,
        [Parameter(Mandatory = $true)][string]$Sha256
    )

    if (Test-Path -LiteralPath $Path) {
        $actual = (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actual -eq $Sha256) {
            return
        }
        throw "$Path 已存在但 SHA-256 与脚本固定的官方值不一致，请检查或删除后重试。"
    }
    if (-not (Get-Command curl.exe -ErrorAction SilentlyContinue)) {
        throw "需要 Windows 自带的 curl.exe 才能下载演示二进制。"
    }
    $downloadUrl = $Url
    if ($env:JIAOYI_GITHUB_RELEASE_PROXY) {
        $prefix = $env:JIAOYI_GITHUB_RELEASE_PROXY
        if (-not $prefix.EndsWith("/")) { $prefix = $prefix + "/" }
        $downloadUrl = $prefix + $Url
    }
    Write-Host "正在下载 $(Split-Path -Leaf $Path)（固定版本，校验 SHA-256）…"
    $temp = "$Path.download"
    & curl.exe -k -L --fail --retry 2 --connect-timeout 20 --max-time 900 -o $temp $downloadUrl
    if ($LASTEXITCODE -ne 0) {
        Remove-Item -LiteralPath $temp -ErrorAction SilentlyContinue
        throw "下载失败。网络受限时可先设置 JIAOYI_GITHUB_RELEASE_PROXY=https://gh-proxy.org/ 再重试。"
    }
    $actual = (Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $Sha256) {
        Remove-Item -LiteralPath $temp -ErrorAction SilentlyContinue
        throw "下载文件的 SHA-256 校验失败：$temp"
    }
    Move-Item -LiteralPath $temp -Destination $Path -Force
}

function Get-MinioProcess {
    if (-not (Test-Path -LiteralPath $pidFile)) { return $null }
    $raw = Get-Content -LiteralPath $pidFile -ErrorAction SilentlyContinue | Select-Object -First 1
    $processIdNumber = 0
    if (-not [int]::TryParse([string]$raw, [ref]$processIdNumber)) { return $null }
    $process = Get-Process -Id $processIdNumber -ErrorAction SilentlyContinue
    if ($process -and $process.ProcessName -eq "minio") { return $process }
    return $null
}

if ($Action -eq "stop") {
    $process = Get-MinioProcess
    if ($process) {
        Stop-Process -Id $process.Id -Force
        Write-Host "已停止 MinIO（PID $($process.Id)）；数据仍保留在 $dataDir"
    } else {
        Write-Host "MinIO 未在运行。"
    }
    Remove-Item -LiteralPath $pidFile -ErrorAction SilentlyContinue
    exit 0
}

if ($Action -eq "status") {
    $process = Get-MinioProcess
    if ($process) {
        Write-Host "MinIO 正在运行：PID $($process.Id)，S3 http://127.0.0.1:9000，控制台 http://127.0.0.1:9001"
    } else {
        Write-Host "MinIO 未在运行。"
    }
    exit 0
}

New-Item -ItemType Directory -Force -Path $localDir, $dataDir, $mcConfigDir | Out-Null
Get-ReleaseBinary -Path $minioExe -Url $minioUrl -Sha256 $minioSha256
Get-ReleaseBinary -Path $mcExe -Url $mcUrl -Sha256 $mcSha256

$process = Get-MinioProcess
if (-not $process) {
    # 这些演示凭据与 application.yml 默认值相同；生产必须覆盖。
    $env:MINIO_ROOT_USER = $minioUser
    $env:MINIO_ROOT_PASSWORD = $minioPassword
    $env:MINIO_API_CORS_ALLOW_ORIGIN = $corsOrigins
    $process = Start-Process -FilePath $minioExe `
        -ArgumentList @("server", $dataDir, "--address", ":9000", "--console-address", ":9001") `
        -PassThru -WindowStyle Hidden -RedirectStandardOutput $logOut -RedirectStandardError $logErr
    Set-Content -LiteralPath $pidFile -Value $process.Id -Encoding Ascii

    $ready = $false
    for ($i = 0; $i -lt 120; $i++) {
        if ($process.HasExited) { break }
        try {
            $response = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:9000/minio/health/live" -TimeoutSec 2
            if ($response.StatusCode -eq 200) {
                $ready = $true
                break
            }
        } catch {
            # 启动过程中连接失败是正常的，继续轮询。
        }
        Start-Sleep -Milliseconds 500
    }
    if (-not $ready) {
        try { Stop-Process -Id $process.Id -Force } catch { }
        Remove-Item -LiteralPath $pidFile -ErrorAction SilentlyContinue
        throw "MinIO 未能启动；请查看 $logErr"
    }
    Write-Host "MinIO 已启动（PID $($process.Id)）：S3 http://127.0.0.1:9000，控制台 http://127.0.0.1:9001"
} else {
    Write-Host "MinIO 已在运行（PID $($process.Id)）。"
}

$alias = "jiaoyi-demo"
& $mcExe --config-dir $mcConfigDir alias set $alias "http://127.0.0.1:9000" $minioUser $minioPassword | Out-Host
if ($LASTEXITCODE -ne 0) { throw "mc alias set 失败。" }
& $mcExe --config-dir $mcConfigDir mb --ignore-existing "$alias/$bucket" | Out-Host
if ($LASTEXITCODE -ne 0) { throw "创建/确认桶 $bucket 失败。" }
# 兜底清理未被确认的暂存对象：应用层定时清理之外，再用生命周期规则回收 staging/ 下的孤儿对象。
$ilmRules = & $mcExe --config-dir $mcConfigDir ilm rule ls "$alias/$bucket" --json 2>$null | Out-String
if ($ilmRules -notmatch '"Prefix"\s*:\s*"staging/"') {
    & $mcExe --config-dir $mcConfigDir ilm rule add --prefix "staging/" --expire-days "1" "$alias/$bucket" | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "配置暂存对象生命周期规则失败。" }
    Write-Host "已配置暂存对象生命周期规则：staging/ 前缀对象 1 天后过期"
}
Write-Host "私有桶就绪：$bucket（本地演示凭据 $minioUser / 仅用于演示）"
