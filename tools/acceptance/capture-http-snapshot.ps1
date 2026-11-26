#Requires -Version 7.0
<#
.SYNOPSIS
  HTTP-only CGM 快照：不依赖 adb，直连手机 IP 的 18282 调试 API。

.DESCRIPTION
  用于 adb 断联时继续取证。只发只读查询，不改变泵状态。
  产物默认写到 D:\Programming\temp\cgm-accept-yyyyMMdd\http-snapshot-<timestamp>\。

  用法：
    $env:CX2_HTTP_PASSWORD = '...'
    .\capture-http-snapshot.ps1 -ApiBase http://192.168.8.53:18282

  也可以显式传密码：
    .\capture-http-snapshot.ps1 -ApiBase http://192.168.8.53:18282 -ApiPassword '...'
#>
[CmdletBinding()]
param(
    [string]$ApiBase = 'http://127.0.0.1:18282',
    [string]$ApiUser = 'admin',
    [string]$ApiPassword = $env:CX2_HTTP_PASSWORD,
    [string]$OutRoot = 'D:\Programming\temp',
    [int]$StreamSeconds = 3
)

$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($ApiPassword)) {
    throw 'HTTP API password missing; pass -ApiPassword or set CX2_HTTP_PASSWORD.'
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$dayDir = Join-Path $OutRoot ("cgm-accept-" + (Get-Date -Format 'yyyyMMdd'))
$outDir = Join-Path $dayDir "http-snapshot-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$pair = "${ApiUser}:${ApiPassword}"
$b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair))
$headers = @{ Authorization = "Basic $b64"; 'Content-Type' = 'application/json' }

function Save-ApiJson([string]$Name, [string]$Path) {
    try {
        Invoke-RestMethod -Uri "$ApiBase$Path" -Headers $headers -TimeoutSec 20 |
            ConvertTo-Json -Depth 30 | Set-Content -LiteralPath (Join-Path $outDir "$Name.json") -Encoding utf8
    } catch {
        $_.Exception.Message | Set-Content -LiteralPath (Join-Path $outDir "$Name.error.txt") -Encoding utf8
    }
}

function Send-Read([string]$Name, [int]$OpCode, [string]$Cargo = '') {
    $body = @{ cargo = $Cargo; opCode = $OpCode; characteristic = 'CURRENT_STATUS' } | ConvertTo-Json -Compress
    try {
        Invoke-RestMethod -Uri "$ApiBase/api/pump/messages" -Method Post -Headers $headers -Body $body -TimeoutSec 35 |
            ConvertTo-Json -Depth 30 | Set-Content -LiteralPath (Join-Path $outDir "$Name.json") -Encoding utf8
    } catch {
        $_.Exception.Message | Set-Content -LiteralPath (Join-Path $outDir "$Name.error.txt") -Encoding utf8
    }
}

$endpoints = [ordered]@{
    root             = '/'
    pumpCurrent      = '/api/pump/current'
    pumpConnected    = '/api/pump/connected'
    historyStatus    = '/api/historylog/status'
    historyStats     = '/api/historylog/stats'
    historyTypes     = '/api/historylog/types'
    queryStats       = '/api/query/stats'
    diagState        = '/api/diag/state'
    diagIncident     = '/api/diag/incident/latest'
}
foreach ($k in $endpoints.Keys) { Save-ApiJson $k $endpoints[$k] }

Send-Read 'cgmStatus' 80
Send-Read 'homeMirror' 56
Send-Read 'controlIQ' -78
Send-Read 'lastBG' 50
Send-Read 'streamReadiness' -58 '00'
Send-Read 'featuresDexcom' -96 '04'
Send-Read 'featuresAbbott' -96 '05'
Send-Read 'timeSinceReset' 54

$curl = Get-Command curl.exe -ErrorAction SilentlyContinue
if ($curl) {
    $out = Join-Path $outDir 'pump-messages-window.ndjson'
    & $curl.Source --silent --max-time $StreamSeconds -H "Authorization: $($headers.Authorization)" "$ApiBase/api/pump/messages" 2>$null |
        Set-Content -LiteralPath $out -Encoding utf8
    # curl 的 --max-time 会返回 28；这是预期的窗口截断，不让脚本整体失败。
    $global:LASTEXITCODE = 0
}

$meta = [ordered]@{
    capturedAt = (Get-Date).ToString('o')
    apiBase    = $ApiBase
    outDir     = $outDir
    mode       = 'http-only (no adb)'
}
$meta | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $outDir 'meta.json') -Encoding utf8

Write-Host "HTTP snapshot saved: $outDir"
