#Requires -Version 7.0
<#
.SYNOPSIS
  CGM / Control-IQ 验收取证：一个 case 一个目录，抓 logcat、HTTP 快照和截图。

.DESCRIPTION
  只做取证，不改泵、不发控制命令。默认面向 t:slim X2 + Dexcom G7。
  需要先 adb forward tcp:18282 tcp:18282，并在 App 设置里启用 HTTP 调试 API、配置密码。

  用法：
    # 开始一个 case（后台启动 logcat 与 /api/pump/messages 流）
    .\capture-case.ps1 -CaseId A2-2min-disconnect -Action start

    # 测试过程中随时补快照
    .\capture-case.ps1 -CaseId A2-2min-disconnect -Action snapshot

    # 结束
    .\capture-case.ps1 -CaseId A2-2min-disconnect -Action stop

  密码从环境变量 CX2_HTTP_PASSWORD 读取，或显式 -ApiPassword；不要写进仓库。
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$CaseId,

    [ValidateSet('start', 'snapshot', 'stop')]
    [string]$Action = 'start',

    [string]$OutRoot = 'D:\Programming\temp',
    [string]$Adb = 'D:\winapps\android-sdk\platform-tools\adb.exe',
    [string]$Serial = '',
    [string]$ApiBase = 'http://127.0.0.1:18282',
    [string]$ApiUser = 'admin',
    [string]$ApiPassword = $env:CX2_HTTP_PASSWORD,
    [string]$PumpModel = 'X2',
    [string]$CgmModel = 'G7',
    [int]$StreamSeconds = 3
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $Adb)) {
    throw "adb not found: $Adb"
}

$adbArgs = @()
if ($Serial) { $adbArgs += @('-s', $Serial) }

$dayDir = Join-Path $OutRoot ("cgm-accept-" + (Get-Date -Format 'yyyyMMdd'))
$caseDir = Join-Path $dayDir $CaseId

function Write-Utf8([string]$Path, [string]$Text) {
    $Text | Set-Content -LiteralPath $Path -Encoding utf8
}

function Get-ApiHeaders {
    if ([string]::IsNullOrWhiteSpace($ApiPassword)) { return $null }
    $pair = "${ApiUser}:${ApiPassword}"
    $b64 = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes($pair))
    return @{ Authorization = "Basic $b64" }
}

function Save-ApiJson([string]$Name, [string]$Path, $Headers) {
    if ($null -eq $Headers) { return }
    $out = Join-Path $caseDir "$Name.json"
    try {
        Invoke-RestMethod -Uri "$ApiBase$Path" -Headers $Headers -TimeoutSec 20 |
            ConvertTo-Json -Depth 30 | Set-Content -LiteralPath $out -Encoding utf8
    } catch {
        Write-Utf8 "$out.error.txt" $_.Exception.Message
    }
}

function Save-TextCommand([string]$Name, [string[]]$CommandArgs) {
    $out = Join-Path $caseDir "$Name.txt"
    try {
        & $Adb @adbArgs @CommandArgs 2>&1 | Out-String | Set-Content -LiteralPath $out -Encoding utf8
    } catch {
        Write-Utf8 "$out.error.txt" $_.Exception.Message
    }
}

function Save-Screenshot {
    $dir = Join-Path $caseDir 'screens'
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $name = "screen-" + (Get-Date -Format 'HHmmss') + ".png"
    $out = Join-Path $dir $name
    Start-Process -FilePath $Adb -ArgumentList ($adbArgs + @('exec-out', 'screencap', '-p')) `
        -RedirectStandardOutput $out -Wait -NoNewWindow
}

function Save-ApiSnapshot {
    $headers = Get-ApiHeaders
    if ($null -eq $headers) {
        Write-Utf8 (Join-Path $caseDir 'api-skipped.txt') 'CX2_HTTP_PASSWORD is empty; HTTP snapshots skipped.'
        return
    }

    $stamp = Get-Date -Format 'HHmmss'
    $dir = Join-Path $caseDir 'http'
    New-Item -ItemType Directory -Force -Path $dir | Out-Null

    $map = [ordered]@{
        'pump-current'     = '/api/pump/current'
        'pump-connected'   = '/api/pump/connected'
        'query-stats'      = '/api/query/stats'
        'history-status'   = '/api/historylog/status'
        'history-stats'    = '/api/historylog/stats'
        'history-types'    = '/api/historylog/types'
        'diag-state'       = '/api/diag/state'
        'diag-incident'    = '/api/diag/incident/latest'
    }
    foreach ($k in $map.Keys) {
        Save-ApiJson "http/$stamp-$k" $map[$k] $headers
    }

    # /api/pump/messages 是无限 NDJSON 流：用 curl 截一个短窗口，避免 Invoke-WebRequest 挂住。
    $curl = Get-Command curl.exe -ErrorAction SilentlyContinue
    if ($curl) {
        $auth = $headers.Authorization
        $out = Join-Path $dir "$stamp-pump-messages-window.ndjson"
        & $curl.Source --silent --max-time $StreamSeconds -H "Authorization: $auth" "$ApiBase/api/pump/messages" 2>$null |
            Set-Content -LiteralPath $out -Encoding utf8
    }
}

function Start-Stream {
    $headers = Get-ApiHeaders
    if ($null -eq $headers) { return }
    $curl = Get-Command curl.exe -ErrorAction SilentlyContinue
    if (-not $curl) {
        Write-Utf8 (Join-Path $caseDir 'stream-skipped.txt') 'curl.exe not found; pump message stream skipped.'
        return
    }

    $out = Join-Path $caseDir 'pump-messages.ndjson'
    $err = Join-Path $caseDir 'pump-messages.err.txt'
    $auth = $headers.Authorization
    $p = Start-Process -FilePath $curl.Source `
        -ArgumentList @('--silent', '--no-buffer', '--max-time', '3600', '-H', "Authorization: $auth", "$ApiBase/api/pump/messages") `
        -RedirectStandardOutput $out -RedirectStandardError $err -PassThru -WindowStyle Hidden
    $p.Id | Set-Content -LiteralPath (Join-Path $caseDir 'stream.pid') -Encoding ascii
}

function Save-LogcatDump {
    $out = Join-Path $caseDir 'logcat-dump.txt'
    try {
        & $Adb @adbArgs logcat -d -b main -v threadtime 2>&1 |
            Out-String | Set-Content -LiteralPath $out -Encoding utf8
    } catch {
        Write-Utf8 "$out.error.txt" $_.Exception.Message
    }
}

function Stop-ProcessFile([string]$Name) {
    $pidFile = Join-Path $caseDir "$Name.pid"
    if (-not (Test-Path -LiteralPath $pidFile)) { return }
    $procId = Get-Content -LiteralPath $pidFile | Select-Object -First 1
    if ($procId -match '^\d+$') {
        try { Stop-Process -Id ([int]$procId) -Force -ErrorAction Stop } catch { }
    }
    Remove-Item -LiteralPath $pidFile -Force -ErrorAction SilentlyContinue
}

if ($Action -eq 'start') {
    New-Item -ItemType Directory -Force -Path $caseDir | Out-Null

    $appDump = ''
    try { $appDump = (& $Adb @adbArgs shell dumpsys package com.jwoglom.controlx2 2>&1 | Out-String) } catch { }
    Write-Utf8 (Join-Path $caseDir 'device-package.txt') $appDump
    $versionName = ''
    if ($appDump -match 'versionName=([^\s]+)') { $versionName = $Matches[1] }

    $deviceModel = ''
    $androidVersion = ''
    try { $deviceModel = (& $Adb @adbArgs shell getprop ro.product.model 2>&1 | Out-String).Trim() } catch { }
    try { $androidVersion = (& $Adb @adbArgs shell getprop ro.build.version.release 2>&1 | Out-String).Trim() } catch { }

    $meta = [ordered]@{
        caseId         = $CaseId
        startedAt      = (Get-Date).ToString('o')
        endedAt        = $null
        pumpModel      = $PumpModel
        cgmModel       = $CgmModel
        apiBase        = $ApiBase
        serial         = $Serial
        deviceModel    = $deviceModel
        androidVersion = $androidVersion
        appVersionName = $versionName
        adb            = $Adb
    }
    $meta | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $caseDir 'meta.json') -Encoding utf8

    & $Adb @adbArgs logcat -b main -c 2>$null | Out-Null
    $logPath = Join-Path $caseDir 'logcat.txt'
    $logErr = Join-Path $caseDir 'logcat.err.txt'
    $p = Start-Process -FilePath $Adb `
        -ArgumentList ($adbArgs + @('logcat', '-b', 'main', '-v', 'threadtime')) `
        -RedirectStandardOutput $logPath -RedirectStandardError $logErr -PassThru -WindowStyle Hidden
    $p.Id | Set-Content -LiteralPath (Join-Path $caseDir 'logcat.pid') -Encoding ascii

    Start-Stream

    Write-Utf8 (Join-Path $caseDir 'README.txt') @'
证据说明：
  logcat.txt                 主缓冲区实时 logcat
  logcat-dump.txt            停止时从主缓冲区补抓的完整 logcat（推荐用于 hex2msg）
  pump-messages.ndjson       App 解码消息流（/api/pump/messages）
  http/                      各端点快照
  screens/                   现场截图
  meta.json                  case 元信息
  hex2msg.ps1 产生的 hex.txt 可直接喂给 pumpx2 cliparser bulkparse
'@

    Start-Sleep -Seconds 1
    Save-ApiSnapshot
    Write-Host "case started: $caseDir"
    return
}

if (-not (Test-Path -LiteralPath $caseDir)) {
    throw "case directory not found: $caseDir. Run -Action start first."
}

Save-ApiSnapshot
Save-Screenshot

if ($Action -eq 'stop') {
    Stop-ProcessFile 'logcat'
    Save-LogcatDump
    Stop-ProcessFile 'stream'
    Save-TextCommand 'dumpsys-notification' @('shell', 'dumpsys', 'notification')
    Save-TextCommand 'dumpsys-bluetooth' @('shell', 'dumpsys', 'bluetooth_manager')

    $metaPath = Join-Path $caseDir 'meta.json'
    $meta = Get-Content -LiteralPath $metaPath -Raw | ConvertFrom-Json
    $meta.endedAt = (Get-Date).ToString('o')
    $meta | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $metaPath -Encoding utf8
    Write-Host "case stopped: $caseDir"
}
