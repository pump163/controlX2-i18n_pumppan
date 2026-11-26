#Requires -Version 7.0
<#
.SYNOPSIS
  从 capture-case.ps1 抓到的 logcat 中提取 TandemBluetoothHandler 的 TX/RX 原始 hex。
  App 的 logcat prefix 可能是 MUA（MainActivity）或 MWC（CommService），默认按 CX2: 宽匹配。

.DESCRIPTION
  PumpX2 在 DEBUG 级别打印 characteristic 原始字节：
    SUCCESS: Writing <0x...> to CURRENT_STATUS
    Received CURRENT_STATUS response, txId 5: 00...
  本脚本把它们抽成 hex.txt / hex.csv；hex.txt 可直接给 pumpx2 cliparser：
    java -jar cliparser.jar bulkparse hex.txt

  注意：如果只用 App 文件日志而不是 logcat，默认 ShouldLogToFile 只收 INFO+，
  抓不到这些 DEBUG hex；需要在设置里开 verbose file logging，或直接用 logcat。
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Logcat,

    [string]$OutDir = '',
    [string]$FilterTag = 'CX2:',
    [string]$CliJar = '',
    [string]$Year = (Get-Date -Format 'yyyy')
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $Logcat)) { throw "logcat not found: $Logcat" }
if (-not $OutDir) { $OutDir = Split-Path -Parent (Resolve-Path -LiteralPath $Logcat) }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$rows = New-Object System.Collections.Generic.List[object]
$lineNo = 0

foreach ($line in Get-Content -LiteralPath $Logcat -Encoding utf8) {
    $lineNo++
    if ($line -notmatch [regex]::Escape($FilterTag)) { continue }

    # 11-26 12:34:56.789 ... CX2:MWC:TandemBluetoothHandler: ...
    $time = ''
    if ($line -match '^(\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3})') {
        $time = "$Year-$($Matches[1])"
    }

    # TX: SUCCESS: Writing <0x...> to CURRENT_STATUS
    if ($line -match 'SUCCESS: Writing <(0x[0-9a-fA-F]+|[0-9a-fA-F]+)> to ([A-Za-z0-9_]+)') {
        $rows.Add([pscustomobject]@{
            time           = $time
            direction      = 'TX'
            characteristic = $Matches[2]
            hex            = ($Matches[1] -replace '0x', '')
            line           = $lineNo
        })
        continue
    }

    # RX: Received CURRENT_STATUS response, txId 5: 00...
    if ($line -match 'Received\s+([A-Za-z0-9_]+)\s+response,\s+txId\s+\d+:\s+([0-9a-fA-F]+)') {
        $rows.Add([pscustomobject]@{
            time           = $time
            direction      = 'RX'
            characteristic = $Matches[1]
            hex            = $Matches[2]
            line           = $lineNo
        })
        continue
    }

    # RX 变体：Processed CURRENT_STATUS response (..): ... (00...) (...)
    if ($line -match 'Processed\s+([A-Za-z0-9_]+)\s+response.*?\(([0-9a-fA-F]{8,})\)') {
        $rows.Add([pscustomobject]@{
            time           = $time
            direction      = 'RX'
            characteristic = $Matches[1]
            hex            = $Matches[2]
            line           = $lineNo
        })
    }
}

$csv = Join-Path $OutDir 'hex.csv'
$rows | Export-Csv -LiteralPath $csv -NoTypeInformation -Encoding utf8

$hexTxt = Join-Path $OutDir 'hex.txt'
$rows | ForEach-Object {
    "$($_.hex) # $($_.time) $($_.direction) $($_.characteristic) line=$($_.line)"
} | Set-Content -LiteralPath $hexTxt -Encoding utf8

Write-Host "extracted $($rows.Count) TX/RX frames"
Write-Host "  $csv"
Write-Host "  $hexTxt"

if ($CliJar) {
    if (-not (Test-Path -LiteralPath $CliJar)) { throw "cliparser jar not found: $CliJar" }
    $java = Get-Command java.exe -ErrorAction SilentlyContinue
    if (-not $java) { throw 'java.exe not found in PATH' }
    $parsed = Join-Path $OutDir 'parsed.txt'
    & $java.Source -jar $CliJar bulkparse $hexTxt 2>&1 | Set-Content -LiteralPath $parsed -Encoding utf8
    Write-Host "  $parsed"
}
