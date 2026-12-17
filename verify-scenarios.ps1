<#
.SYNOPSIS
    Проверка обязательных сценариев QA-сервиса

.DESCRIPTION
    Прогоняет сценарии S1, S2, S3, S4, S5a, S5b через REST API QA-сервиса,
    проверяет qaStatus и firstErrorStage, печатает журнал событий,
    сводку по проекту, историю запусков и проверяет повторный запуск (rerun).

.PARAMETER BaseUrl
    Базовый URL сервиса. По умолчанию http://localhost:8080

.PARAMETER ProjectId
    ID проекта. По умолчанию P1

.PARAMETER ProfileId
    ID тестового профиля. По умолчанию PR1

.EXAMPLE
    .\verify-scenarios.ps1

#>
param(
    [string]$BaseUrl   = 'http://localhost:8080',
    [string]$ProjectId = 'P1',
    [string]$ProfileId = 'PR1'
)

$ErrorActionPreference = 'Stop'
$base    = $BaseUrl.TrimEnd('/')
$project = $ProjectId
$profile = $ProfileId

# ------------------------------------------------------------
# Вспомогательные функции
# ------------------------------------------------------------
function Show-Section([string]$t) {
    Write-Host ''
    Write-Host ('=' * 70) -ForegroundColor DarkGray
    Write-Host $t -ForegroundColor Cyan
    Write-Host ('=' * 70) -ForegroundColor DarkGray
}

function Invoke-JsonPost([string]$url, $bodyObj) {
    $json  = $bodyObj | ConvertTo-Json -Compress
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($json)
    return Invoke-RestMethod -Method Post -Uri $url -ContentType 'application/json; charset=utf-8' -Body $bytes
}

function Invoke-JsonPostEmpty([string]$url) {
    return Invoke-RestMethod -Method Post -Uri $url
}

function Coalesce($value, $fallback) {
    if ($null -eq $value -or $value -eq '') { return $fallback }
    return $value
}

function Run-One([string]$sid, [string]$title, [string]$expectedStatus, [string]$expectedErrStage) {
    Show-Section ("{0}  [{1}]" -f $title, $sid)

    # 1) Создать запуск
    $created = Invoke-JsonPost "$base/api/runs" @{
        projectId  = $project
        scenarioId = $sid
        profileId  = $profile
    }
    Write-Host ("qaRunId : {0}" -f $created.qaRunId) -ForegroundColor Yellow

    # 2) Выполнить
    $run = Invoke-JsonPostEmpty "$base/api/runs/$($created.qaRunId)/run"

    # 3) Печать
    $statusColor = if ($run.qaStatus -eq 'SUCCESS') { 'Green' } else { 'Red' }
    Write-Host ("qaStatus        : {0}" -f $run.qaStatus) -ForegroundColor $statusColor
    Write-Host ("firstErrorStage : {0}" -f (Coalesce $run.firstErrorStage '-'))
    Write-Host ("expectedReward  : {0}" -f $run.expectedReward)

    Write-Host ''
    Write-Host 'Journal:' -ForegroundColor Magenta
    $run.events |
        Select-Object seqNo, stage, source, comparison, expected, actual |
        Format-Table -AutoSize | Out-String | Write-Host

    # 4) Ассерты
    if ($run.qaStatus -ne $expectedStatus) {
        throw ("FAIL {0}: expected qaStatus={1}, got {2}" -f $sid, $expectedStatus, $run.qaStatus)
    }
    if ($expectedErrStage -ne '-' -and $run.firstErrorStage -ne $expectedErrStage) {
        throw ("FAIL {0}: expected firstErrorStage={1}, got {2}" -f $sid, $expectedErrStage, $run.firstErrorStage)
    }
    Write-Host ("OK: {0}" -f $sid) -ForegroundColor Green
    return $run
}

# ------------------------------------------------------------
# 0. Список сценариев
# ------------------------------------------------------------
Show-Section 'Scenarios'
Invoke-RestMethod "$base/api/scenarios" |
    Format-Table scenarioId, expectedStatus, expectedReward -AutoSize |
    Out-String | Write-Host

# ------------------------------------------------------------
# 1..6. Обязательные сценарии (S1..S5b)
# ------------------------------------------------------------
Run-One 'S1'  '1. Success with reward'                 'SUCCESS' '-'             | Out-Null
Run-One 'S2'  '2. Success without reward'              'SUCCESS' '-'             | Out-Null
Run-One 'S3'  '3. Missing return event'                'ERROR'   'RETURN_EVENT'  | Out-Null
Run-One 'S4'  '4. Missing required parameter (ivId)'   'ERROR'   'PARAMS'        | Out-Null
Run-One 'S5a' '5a. Wrong status'                       'ERROR'   'TET_STATUS'    | Out-Null
Run-One 'S5b' '5b. Wrong amount'                       'ERROR'   'TET_REWARD'    | Out-Null

# ------------------------------------------------------------
# 7. Сводка по проекту
# ------------------------------------------------------------
Show-Section ('Summary for project {0}' -f $project)
$summary = Invoke-RestMethod "$base/api/projects/$project/summary"
$summary | ConvertTo-Json -Depth 6 | Write-Host

if ($summary.pending -ne 0) {
    throw ("FAIL summary: pending={0}, expected 0" -f $summary.pending)
}
if ($summary.successful -lt 2) {
    throw ("FAIL summary: successful={0}, expected >= 2" -f $summary.successful)
}
if ($summary.failed -lt 4) {
    throw ("FAIL summary: failed={0}, expected >= 4" -f $summary.failed)
}
Write-Host 'OK: summary counts are consistent' -ForegroundColor Green

# ------------------------------------------------------------
# 8. История
# ------------------------------------------------------------
Show-Section ('History for project {0}' -f $project)
$history = Invoke-RestMethod "$base/api/projects/$project/history"
$history |
    Format-Table qaRunId, scenarioId, qaStatus, firstErrorStage -AutoSize |
    Out-String | Write-Host

# ------------------------------------------------------------
# 9. Повторный запуск (rerun) — новый QA_Run_ID, старая история цела
# ------------------------------------------------------------
Show-Section 'Rerun: S1 -> new QA_Run_ID, previous history preserved'
$s1  = $history | Where-Object { $_.scenarioId -eq 'S1' } | Select-Object -First 1
$new = Invoke-JsonPostEmpty "$base/api/runs/$($s1.qaRunId)/rerun"

Write-Host ("old qaRunId: {0}" -f $s1.qaRunId)
Write-Host ("new qaRunId: {0}  qaStatus={1}" -f $new.qaRunId, $new.qaStatus)

if ($new.qaRunId -eq $s1.qaRunId) {
    throw 'FAIL rerun: qaRunId did not change'
}
if ($new.qaStatus -ne 'SUCCESS') {
    throw ("FAIL rerun: qaStatus={0}, expected SUCCESS" -f $new.qaStatus)
}

$histAfter = Invoke-RestMethod "$base/api/projects/$project/history"
Write-Host ("history count: {0} (expected {1})" -f $histAfter.Count, ($history.Count + 1))
if ($histAfter.Count -ne ($history.Count + 1)) {
    throw ("FAIL rerun: history count {0}, expected {1}" -f $histAfter.Count, ($history.Count + 1))
}
# Старый запуск не перезаписан
$oldAgain = Invoke-RestMethod "$base/api/runs/$($s1.qaRunId)"
if ($oldAgain.qaRunId -ne $s1.qaRunId) {
    throw 'FAIL rerun: previous run was overwritten'
}
Write-Host 'OK: rerun created a new run, previous one preserved' -ForegroundColor Green

# ------------------------------------------------------------
# 10. Финальный вердикт
# ------------------------------------------------------------
Show-Section 'RESULT'
Write-Host 'ALL CHECKS PASSED' -ForegroundColor Green
Write-Host ("Total runs in project {0}: {1}" -f $project, $histAfter.Count)