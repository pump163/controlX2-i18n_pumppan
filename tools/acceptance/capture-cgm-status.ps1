#Requires -Version 7.0
<#
.SYNOPSIS
  通用 CGM 初测快速状态快照：只读查询 CGM/CIQ/LastBG/readiness/feature flags。

.DESCRIPTION
  用于 G7 / FSL2 初测过程中反复执行，不改变泵状态。
  产物写到 D:\Programming\temp\cgm-accept-yyyyMMdd\cgm-status-<timestamp>\。
  可直连手机 IP，不依赖 adb forward。

  用法：
    .\capture-cgm-status.ps1 -ReadPasswordFromPrefs
    .\capture-cgm-status.ps1 -ApiBase http://192.168.8.53:18282 -ApiPassword $env:CX2_HTTP_PASSWORD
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

$isLocalApi = $ApiBase -match '^http://(127\.0\.0\.1|localhost)(:\d+)?'
$needsAdb = $ReadPasswordFromPrefs -or $isLocalApi
if ($needsAdb -and -not (Test-Path -LiteralPath $Adb)) { throw "adb not found: $Adb" }
$adbArgs = @()
if ($Serial) { $adbArgs += @('-s', $Serial) }

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$dayDir = Join-Path $OutRoot ("cgm-accept-" + (Get-Date -Format 'yyyyMMdd'))
$outDir = Join-Path $dayDir "cgm-status-$stamp"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

function Read-PrefValue([string]$Name) {
    if (-not $ReadPasswordFromPrefs) { return $null }
    try {
        $raw = (& $Adb @adbArgs shell "run-as $Package cat shared_prefs/WearX2.xml" 2>&1 | Out-String)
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

if ($isLocalApi) {
    & $Adb @adbArgs forward tcp:18282 tcp:18282 | Out-Null
}

$pair = "${ApiUser}:${ApiPassword}"
$b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair))
$headers = @{ Authorization = "Basic $b64"; 'Content-Type' = 'application/json' }

function Send-Read([string]$Name, [int]$OpCode, [string]$Cargo = '') {
    $body = @{ cargo = $Cargo; opCode = $OpCode; characteristic = 'CURRENT_STATUS' } | ConvertTo-Json -Compress
    try {
        Invoke-RestMethod -Uri "$ApiBase/api/pump/messages" -Method Post -Headers $headers -Body $body -TimeoutSec 35
    } catch {
        [ordered]@{ error = $_.Exception.Message; name = $Name; opCode = $OpCode; cargo = $Cargo }
    }
}

$reads = [ordered]@{
    cgmStatus        = Send-Read 'CGMStatusRequest' 80
    homeMirror       = Send-Read 'HomeScreenMirrorRequest' 56
    controlIQ        = Send-Read 'ControlIQInfoV2Request' -78
    lastBG           = Send-Read 'LastBGRequest' 50
    streamReadiness  = Send-Read 'StreamDataReadinessRequest' -58 '00'
    featuresDexcom   = Send-Read 'PumpFeaturesV2Request(Dexcom)' -96 '04'
    featuresAbbott   = Send-Read 'PumpFeaturesV2Request(Abbott)' -96 '05'
    timeSinceReset   = Send-Read 'TimeSinceResetRequest' 54
}

$params = [ordered]@{}
foreach ($k in $reads.Keys) {
    $params[$k] = if ($reads[$k] -and $reads[$k].params) { $reads[$k].params } else { $null }
}

$summary = [ordered]@{
    capturedAt              = (Get-Date).ToString('o')
    outputDir               = $outDir
    cgmSessionState         = $params.cgmStatus.sessionState
    cgmSessionStateId       = $params.cgmStatus.sessionStateId
    sensorStartedTimestamp  = $params.cgmStatus.sensorStartedTimestamp
    lastCalibrationTimestamp= $params.cgmStatus.lastCalibrationTimestamp
    cgmDisplayData          = $params.homeMirror.cgmDisplayData
    cgmTrendIcon            = $params.homeMirror.cgmTrendIcon
    apControlStateIcon      = $params.homeMirror.apControlStateIcon
    closedLoopEnabled       = $params.controlIQ.closedLoopEnabled
    controlStateType        = $params.controlIQ.controlStateType
    lastBG                  = $params.lastBG
    fsl2ReadinessId         = $params.streamReadiness.freestyleLibre2ReadinessId
    dexcomFeatureBitmask    = $params.featuresDexcom.pumpFeaturesBitmask
    dexcomFeatures          = $params.featuresDexcom.dexcomFeatures
    abbottFeatureBitmask    = $params.featuresAbbott.pumpFeaturesBitmask
    abbottFeatures          = $params.featuresAbbott.abbottFeatures
    pumpTimeSinceReset      = $params.timeSinceReset.pumpTimeSinceReset
}

$reads | ConvertTo-Json -Depth 30 | Set-Content -LiteralPath (Join-Path $outDir 'cgm-status.json') -Encoding utf8
$summary | ConvertTo-Json -Depth 20 | Set-Content -LiteralPath (Join-Path $outDir 'cgm-summary.json') -Encoding utf8
$summary | ConvertTo-Json -Depth 20
