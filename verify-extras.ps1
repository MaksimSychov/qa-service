<#
.SYNOPSIS
    Проверка дополнительных сбоев S6, S7.
.DESCRIPTION
    S6 - EMULATOR_TIMEOUT (нет ответа Survey Studio)
    S7 - DUPLICATE_RETURN (повторная передача события)
#>
param(
    [string]$BaseUrl   = 'http://localhost:8080',
    [string]$ProjectId = 'P1',
    [string]$ProfileId = 'PR1'
)
$ErrorActionPreference = 'Stop'
$base = $BaseUrl.TrimEnd('/')

function Invoke-JsonPost([string]$url, $body) {
    $bytes = [System.Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Compress))
    return Invoke-RestMethod -Method Post -Uri $url -ContentType 'application/json; charset=utf-8' -Body $bytes
}

function Run-One([string]$sid, [string]$title, [string]$expectedStage) {
    Write-Host ''
    Write-Host ("=== {0} [{1}] ===" -f $title, $sid) -ForegroundColor Cyan
    $c = Invoke-JsonPost "$base/api/runs" @{ projectId=$ProjectId; scenarioId=$sid; profileId=$ProfileId }
    $r = Invoke-RestMethod -Method Post "$base/api/runs/$($c.qaRunId)/run"
    Write-Host ("qaStatus={0}, firstErrorStage={1}" -f $r.qaStatus, $r.firstErrorStage)
    $r.events | Select-Object seqNo,stage,source,comparison,expected,actual |
        Format-Table -AutoSize | Out-String | Write-Host
    if ($r.qaStatus -ne 'ERROR')              { throw ("FAIL {0} qaStatus={1}" -f $sid, $r.qaStatus) }
    if ($r.firstErrorStage -ne $expectedStage){ throw ("FAIL {0} firstErrorStage={1}, expected {2}" -f $sid, $r.firstErrorStage, $expectedStage) }
    Write-Host ("OK: {0}" -f $sid) -ForegroundColor Green
}

Run-One 'S6' 'Emulator timeout (no Survey Studio response)' 'SURVEY_COMPLETED'
Run-One 'S7' 'Duplicate return event'                       'DUPLICATE_EVENT'

Write-Host ''
Write-Host 'ALL EXTRA CHECKS PASSED' -ForegroundColor Green