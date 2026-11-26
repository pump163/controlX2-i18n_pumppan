#Requires -Version 7.0
<#
.SYNOPSIS
  CGM 校准验收前置快照：设备/App/泵版本、CGM 空态、HTTP 可用性、历史日志基线。

.DESCRIPTION
  只发送只读查询（PumpVersion / CGMStatus / TimeSinceReset / HomeScreenMirror），
  不发送 RemoteBgEntry，不改变泵状态。
  产物默认写到 D:\Programming\temp\cgm-accept-yyyyMMdd\baseline-<timestamp>\。
  密码优先取 -ApiPassword / CX2_HTTP_PASSWORD；-ReadPasswordFromPrefs 时从 App 私有 prefs 读取，
  不写入任何产物。

  用法：
    .\capture-baseline.ps1 -ReadPasswordFromPrefs
    .\capture-baseline.ps1 -ApiPassword $env:CX2_HTTP_PASSWORD
#>
[CmdletBinding()]
param(
    [string]$OutRoot = 'D:\Programming\temp',
    [string]$Adb = 'D:\winapps\android-sdk\platform-tools\adb.exe',
    [string]$Serial = '',
    [string]$ApiBase = 'http://127.0.0.1:18282',
    [string]$ApiUser = 'admin',
    [string]$ApiPassword = $env:CX2_HTTP_PASSWORD,
    [switch]$ReadPasswordFromPrefs,
    [string]$Package = 'com.jwoglom.controlx2'
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $Adb)) { throw "adb not found: $Adb" }
$adbArgs = @()
if ($Serial) { $adbArgs += @('-s', $Serial) }

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$dayDir = Join-Path $OutRoot ("cgm-accept-" + (Get-Date -Format 'yyyyMMdd'))
$outDir = Join-Path $dayDir "baseline-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

function Write-Utf8([string]$Path, [string]$Text) {
    $Text | Set-Content -LiteralPath $Path -Encoding utf8
}

function Get-AdbText([string[]]$CommandArgs) {
    try { (& $Adb @adbArgs @CommandArgs 2>&1 | Out-String).Trim() } catch { $_.Exception.Message }
}

function Read-PrefValue([string]$Name) {
    if (-not $ReadPasswordFromPrefs) { return $null }
    try {
        $raw = Get-AdbText @('shell', "run-as $Package cat shared_prefs/WearX2.xml")
        $xml = [xml]$raw
        $node = $xml.map.ChildNodes | Where-Object { $_.name -eq $Name } | Select-Object -First 1
        if ($null -eq $node) { return $null }
        if ($node.HasAttribute('value')) { return $node.GetAttribute('value') }
        return $node.InnerText
    } catch { return $null }
}

if ([string]::IsNullOrWhiteSpace($ApiPassword)) {
    $ApiPassword = Read-PrefValue 'http-debug-api-password'
}
if ([string]::IsNullOrWhiteSpace($ApiPassword)) {
    throw 'HTTP API password missing; pass -ApiPassword, set CX2_HTTP_PASSWORD, or use -ReadPasswordFromPrefs'
}

& $Adb @adbArgs forward tcp:18282 tcp:18282 | Out-Null

$pair = "${ApiUser}:${ApiPassword}"
$b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair))
$headers = @{ Authorization = "Basic $b64"; 'Content-Type' = 'application/json' }

function Get-ApiJson([string]$Path) {
    try {
        Invoke-RestMethod -Uri "$ApiBase$Path" -Headers $headers -TimeoutSec 20
    } catch {
        [ordered]@{ error = $_.Exception.Message; path = $Path }
    }
}

function Send-ReadMessage([string]$Name, [int]$OpCode) {
    $body = @{ cargo = ''; opCode = $OpCode; characteristic = 'CURRENT_STATUS' } | ConvertTo-Json -Compress
    try {
        Invoke-RestMethod -Uri "$ApiBase/api/pump/messages" -Method Post -Headers $headers -Body $body -TimeoutSec 35
    } catch {
        [ordered]@{ error = $_.Exception.Message; name = $Name; opCode = $OpCode }
    }
}

function Send-ReadMessageWithCargo([string]$Name, [int]$OpCode, [string]$Cargo) {
    $body = @{ cargo = $Cargo; opCode = $OpCode; characteristic = 'CURRENT_STATUS' } | ConvertTo-Json -Compress
    try {
        Invoke-RestMethod -Uri "$ApiBase/api/pump/messages" -Method Post -Headers $headers -Body $body -TimeoutSec 35
    } catch {
        [ordered]@{ error = $_.Exception.Message; name = $Name; opCode = $OpCode; cargo = $Cargo }
    }
}

$deviceModel = Get-AdbText @('shell', 'getprop ro.product.model')
$androidVersion = Get-AdbText @('shell', 'getprop ro.build.version.release')
$androidSdk = Get-AdbText @('shell', 'getprop ro.build.version.sdk')
$deviceSerial = if ($Serial) { $Serial } else { 'default-adb-device' }

$packageDump = Get-AdbText @('shell', "dumpsys package $Package")
$versionName = if ($packageDump -match 'versionName=([^\s]+)') { $Matches[1] } else { '' }
$versionCode = if ($packageDump -match 'versionCode=([0-9]+)') { $Matches[1] } else { '' }
$lastUpdateTime = if ($packageDump -match 'lastUpdateTime=([^\r\n]+)') { $Matches[1].Trim() } else { '' }

$appBuild = Get-ApiJson '/'
$pumpCurrent = Get-ApiJson '/api/pump/current'
$pumpConnected = Get-ApiJson '/api/pump/connected'
$historyStatus = Get-ApiJson '/api/historylog/status'
$historyStats = Get-ApiJson '/api/historylog/stats'
$historyTypes = Get-ApiJson '/api/historylog/types'
$queryStats = Get-ApiJson '/api/query/stats'
$diagState = Get-ApiJson '/api/diag/state'

$pumpVersion = Send-ReadMessage 'PumpVersionRequest' 84
$cgmStatus = Send-ReadMessage 'CGMStatusRequest' 80
$timeSinceReset = Send-ReadMessage 'TimeSinceResetRequest' 54
$homeMirror = Send-ReadMessage 'HomeScreenMirrorRequest' 56
$controlIQInfo = Send-ReadMessage 'ControlIQInfoV2Request' -78
$lastBG = Send-ReadMessage 'LastBGRequest' 50
$streamReadiness = Send-ReadMessageWithCargo 'StreamDataReadinessRequest' -58 '00'
$pumpFeaturesDexcom = Send-ReadMessageWithCargo 'PumpFeaturesV2Request(Dexcom)' -96 '04'
$pumpFeaturesAbbott = Send-ReadMessageWithCargo 'PumpFeaturesV2Request(Abbott)' -96 '05'

# 只记录安全键，不落 MAC / 密码 / bolus secret。
$prefsSafe = [ordered]@{}
foreach ($k in @('pump-model-name', 'current-pump-sid', 'glucose-unit', 'http-debug-api-enabled', 'unsafe-raw-commands', 'service-enabled', 'pump-setup-complete', 'app-setup-complete', 'insulin-delivery-actions')) {
    $prefsSafe[$k] = Read-PrefValue $k
}

$meta = [ordered]@{
    capturedAt = (Get-Date).ToString('o')
    outputDir = $outDir
    device = [ordered]@{
        serial = $deviceSerial
        model = $deviceModel
        androidVersion = $androidVersion
        sdk = $androidSdk
    }
    app = [ordered]@{
        package = $Package
        versionName = $versionName
        versionCode = $versionCode
        lastUpdateTime = $lastUpdateTime
        build = $appBuild
    }
    pump = [ordered]@{
        current = $pumpCurrent
        connected = $pumpConnected
        version = $pumpVersion
        timeSinceReset = $timeSinceReset
        homeMirror = $homeMirror
        controlIQ = $controlIQInfo
        lastBG = $lastBG
        streamReadiness = $streamReadiness
        featuresDexcom = $pumpFeaturesDexcom
        featuresAbbott = $pumpFeaturesAbbott
    }
    cgm = $cgmStatus
    prefsSafe = $prefsSafe
    history = [ordered]@{
        status = $historyStatus
        stats = $historyStats
        types = $historyTypes
    }
    query = $queryStats
    diag = $diagState
}

$meta | ConvertTo-Json -Depth 30 | Set-Content -LiteralPath (Join-Path $outDir 'baseline.json') -Encoding utf8

$pumpVersionParams = if ($pumpVersion -and $pumpVersion.params) { $pumpVersion.params } else { $null }
$cgmParams = if ($cgmStatus -and $cgmStatus.params) { $cgmStatus.params } else { $null }
$timeParams = if ($timeSinceReset -and $timeSinceReset.params) { $timeSinceReset.params } else { $null }
$homeParams = if ($homeMirror -and $homeMirror.params) { $homeMirror.params } else { $null }

$md = @"
# CGM 校准验收前置快照

- 采集时间：$($meta.capturedAt)
- 设备：$deviceModel / Android $androidVersion (SDK $androidSdk) / serial=$deviceSerial
- App：$Package $versionName (versionCode $versionCode) / lastUpdate $lastUpdateTime
- App build：$($appBuild | ConvertTo-Json -Compress -Depth 10)
- 泵连接：$($pumpCurrent | ConvertTo-Json -Compress -Depth 10)
- 泵版本：$($pumpVersionParams | ConvertTo-Json -Compress -Depth 10)
- 泵时间：$($timeParams | ConvertTo-Json -Compress -Depth 10)
- CGM 状态：$($cgmParams | ConvertTo-Json -Compress -Depth 10)
- 首页镜像：$($homeParams | ConvertTo-Json -Compress -Depth 10)
- Control-IQ：$($controlIQInfo.params | ConvertTo-Json -Compress -Depth 10)
- LastBG：$($lastBG.params | ConvertTo-Json -Compress -Depth 10)
- FSL2 readiness：$($streamReadiness.params | ConvertTo-Json -Compress -Depth 10)
- Dexcom features：$($pumpFeaturesDexcom.params | ConvertTo-Json -Compress -Depth 10)
- Abbott features：$($pumpFeaturesAbbott.params | ConvertTo-Json -Compress -Depth 10)
- 历史日志：$($historyStatus | ConvertTo-Json -Compress -Depth 10)
- 安全 prefs：$($prefsSafe | ConvertTo-Json -Compress -Depth 10)

## 校准后要查的历史类型

- 16  BGHistoryLog（cgmCalibration=1）
- 438 CgmCalibrationG7HistoryLog（bg）
- 439 CgmBleCalibrationEvtG7HistoryLog（isCalibrationAccepted）
- 399 DexcomG7CGMHistoryLog（对照 EGV）
- 210 CgmCalibrationGxHistoryLog（旧代际）
- 160 CgmCalibrationHistoryLog（旧代际）

## FSL2 初测要查的历史类型

- 404 CgmStartSessionFsl2HistoryLog（会话启动）
- 406 CgmJoinSessionFsl2HistoryLog（会话加入；含 join reason）
- 372 CgmDataFsl2HistoryLog（FSL2 EGV 样本）
- 256/399 DexcomG6/G7CGMHistoryLog（对照；应无新增）
- 16  BGHistoryLog（对照；应无新增）

## G7 初测要查的历史类型

- 390 CgmStartSensorReqG7HistoryLog（泵端启动请求）
- 394 CgmJoinSessionG7HistoryLog（会话加入；含 cgmTimestamp/sessionSignature）
- 395 CgmPairingCodeG7HistoryLog（泵保存的 pairing code；产物里注意脱敏）
- 399 DexcomG7CGMHistoryLog（G7 EGV 样本）
- 438 CgmCalibrationG7HistoryLog（G7 校准；G7 通常不校准）
- 439 CgmBleCalibrationEvtG7HistoryLog（G7 BLE 校准事件）
- 441 CgmInactiveG7HistoryLog（泵判定传感器 inactive）
- 443 CgmStopSessionReqG7HistoryLog（停止会话请求）
- 447 CgmStopSessionG7HistoryLog（停止会话；含 reason/duration）
- 16  BGHistoryLog（对照；本次不应新增 RemoteBgEntry）
"@
Write-Utf8 (Join-Path $outDir 'baseline.md') $md

$screens = Join-Path $outDir 'screens'
New-Item -ItemType Directory -Force -Path $screens | Out-Null
$screenPath = Join-Path $screens 'screen.png'
Start-Process -FilePath $Adb -ArgumentList ($adbArgs + @('exec-out', 'screencap', '-p')) `
    -RedirectStandardOutput $screenPath -Wait -NoNewWindow

$summary = [ordered]@{
    outputDir = $outDir
    app = "$versionName ($versionCode)"
    pumpModel = $prefsSafe['pump-model-name']
    pumpSid = $prefsSafe['current-pump-sid']
    connected = $pumpConnected.connected
    cgmSessionState = $cgmParams.sessionState
    lastCalibrationTimestamp = $cgmParams.lastCalibrationTimestamp
    pumpTimeSinceReset = $timeParams.pumpTimeSinceReset
    fsl2ReadinessId = $streamReadiness.params.freestyleLibre2ReadinessId
    dexcomFeatureBitmask = $pumpFeaturesDexcom.params.pumpFeaturesBitmask
    abbottFeatureBitmask = $pumpFeaturesAbbott.params.pumpFeaturesBitmask
    controlIQClosedLoop = $controlIQInfo.params.closedLoopEnabled
    appBuild = $appBuild
    pumpVersion = $pumpVersionParams
    glucoseUnit = $prefsSafe['glucose-unit']
    unsafeRawCommands = $prefsSafe['unsafe-raw-commands']
}
$summary | ConvertTo-Json -Depth 10
