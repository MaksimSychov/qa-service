# QA-сервис для проверки интеграции «Тет-о-твет» и Survey Studio
Автономный Java-сервис, который эмулирует две системы — Survey Studio (опросная платформа) и «Тет-о-твет» (панель вознаграждений). Сервис проходит тестовые сценарии S1–S7, сравнивает ожидаемые и фактические результаты, фиксирует расхождения на конкретном этапе и ведёт подробный журнал событий.

## 1. Требования
- JDK 17+
- Maven 3.9+

## 2. Структура репозитория
```powershell
qa-service/
├── pom.xml
├── README.md
├── .gitignore
├── verify-scenarios.ps1
├── verify-extras.ps1
└── src/
    ├── main/java/ru/nafi/qa/
    │   ├── App.java
    │   ├── db/
    │   │   └── Database.java
    │   ├── emulator/
    │   │   ├── EmulatorResult.java
    │   │   ├── SurveyStudioEmulator.java
    │   │   └── TetOtvetEmulator.java
    │   ├── http/
    │   │   ├── HttpServerApp.java
    │   │   └── JsonUtil.java
    │   ├── model/
    │   │   ├── Dto.java
    │   │   ├── QaEvent.java
    │   │   ├── QaRun.java
    │   │   └── Scenario.java
    │   └── service/
    │       ├── Comparator.java
    │       ├── QaService.java
    │       └── ScenarioRunner.java
    └── test/java/ru/nafi/qa/
        └── QaServiceTest.java
```

## 3. Запуск
```powershell
mvn clean package
java -jar target\qa-service.jar
```

Сервис слушает http://localhost:8080. При первом старте:
- создаётся файл qa.db в текущей директории;
- в нём заводятся таблицы scenario, profile, qa_run, qa_event;
- в scenario добавляются 8 сценариев (S1–S5b, S6, S7);
- в profile добавляется 1 профиль (PR1).

В веб-интерфейсе доступны:
- выбор проекта (поле с автодополнением из уже существующих проектов);
- выбор профиля (PR1 по умолчанию);
- выбор сценария (S1–S7);
- кнопка «Создать и запустить» — создаёт запуск, выполняет его и открывает журнал;
- «Обновить» — принудительно перезагрузить сводку и историю;
- блок «Сводка по проекту» — общее число запусков, успешные, ошибочные, незавершённые + список обнаруженных ошибок;
- блок «История запусков» — все запуски проекта, последние сверху;
- кнопка «Журнал» в строке истории — открывает модальное окно с пошаговым журналом; кнопка «Повторить» — создаёт новый запуск с тем же сценарием (старый не перезаписывается).

## 4. Тестовые данные
- Проект: P1 (создаётся автоматически при первом запуске).
- Профиль: PR1 (создаётся в таблице profile при инициализации).

### Сценарии S1–S7

| Scenario_ID | Описание | expected_status | expected_reward | reward_eligible | fault_type      | Ожидание QA |
|-------------|---|------------------|--------------------------|----------------|------------------|-------------|
| S1          | Успех, с вознаграждением (100) | SUCCESS          | 100                      | true           | —                | SUCCESS, reward 100        |
| S2          | Успех, без вознаграждения (0) | SUCCESS          | 0                        | false          | —                |   SUCCESS, reward 0   |
| S3          | Нет события возврата | ERROR            | 100                      | true           | NO_RETURN        | ERROR / RETURN_EVENT |
| S4          | Отсутствует обязательный параметр (ivId) | ERROR            | 100                      | true           | MISSING_IVID     | ERROR / PARAMS     |
| S5a         | Неверный статус | ERROR            | 100                      | true           | WRONG_STATUS     | ERROR / TET_STATUS |
| S5b         | Неверная сумма (50) | ERROR            | 100                      | true           | WRONG_AMOUNT     | ERROR / TET_REWARD |
| S6          | Таймаут (Survey Studio не отвечает) | ERROR            | 100                      | true           | EMULATOR_TIMEOUT | ERROR / SURVEY_COMPLETED |
| S7          | Повторная передача события | ERROR            | 100                      | true           | DUPLICATE_RETURN | ERROR / DUPLICATE_EVENT |

S1–S5b — обязательные  
S6–S7 — дополнительные

## 5. Архитектура и модель данных
### Ключевые компоненты:
- http.HttpServerApp — REST API и раздача UI (маршрут /).
- service.QaService — оркестрация запусков, работа с БД, сводка.
- service.ScenarioRunner — последовательный вызов эмуляторов.
- service.Comparator — независимое сравнение ожиданий с фактами. Ожидания берутся из scenario (сохраняются до запуска), факты — из результатов эмуляторов. Comparator не даёт эмулятору «готовый результат», а проверяет каждый этап отдельно.
- emulator.SurveyStudioEmulator и emulator.TetOtvetEmulator — изолированные эмуляторы. Чтобы подключить реальные системы, достаточно заменить эти два класса адаптерами (остальной код не меняется).
- db.Database — схема + сид сценариев/профиля, SQLite.
- model — DTO (Dto.java), Scenario, QaRun, QaEvent.

### Модель данных:

| Таблица |	Назначение |	Ключевые поля |
|-|-|-|
|scenario |	определения тестовых сценариев |	scenario_id, name, expected_status, expected_reward, reward_eligible, fault_type |
|profile |	синтетические респонденты |	profile_id, description |
|qa_run |	каждый тестовый запуск |	qa_run_id, project_id, scenario_id, profile_id, interview_uuid, iv_id, qa_status, first_error_stage, created_at, finished_at |
|qa_event |	журнал событий (по строке на этап) |	qa_run_id, seq_no, event_time, stage, source, expected, actual, comparison, error_description |


## 6. REST API
Базовый URL: http://localhost:8080

### 6.1 Таблица эндпоинтов
| Метод |	Маршрут | 	Назначение        |
|-|-|--------------------|
|GET |	/ | 	Веб-интерфейс     |
|GET |	/api/scenarios | 	Список сценариев  |
|GET |	/api/projects |	Список уникальных проектов из qa_run |
|POST |	/api/runs |	Создать тестовый запуск |
|POST |	/api/runs/{id}/run |	Выполнить сценарий |
|GET |	/api/runs/{id} |	Получить итог и журнал |
|GET |	/api/runs/{id}/events |	Только журнал событий |
|POST |	/api/runs/{id}/rerun |	Повторить запуск (новый QA_Run_ID) |
|GET |	/api/projects/{id}/history |	История запусков проекта |
|GET |	/api/projects/{id}/summary |	Сводка по проекту |

### 6.2. Примеры запросов

#### Список сценариев
```powershell
Invoke-RestMethod http://localhost:8080/api/scenarios
```

#### Создать запуск
```powershell
$body = '{"projectId":"P1","scenarioId":"S1","profileId":"PR1"}'
$bytes = [System.Text.Encoding]::UTF8.GetBytes($body)
Invoke-RestMethod -Method Post `
  -Uri http://localhost:8080/api/runs `
  -ContentType 'application/json; charset=utf-8' `
  -Body $bytes
```

#### Запустить сценарий
```powershell
$runId = 'QA-xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx'   # подставьте свой QA_Run_ID
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/runs/$runId/run"
```

#### Получить результат
```powershell
$runId = 'QA-xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx'
Invoke-RestMethod "http://localhost:8080/api/runs/$runId"
```

#### Получить журнал
```powershell
$runId = 'QA-xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx'
Invoke-RestMethod "http://localhost:8080/api/runs/$runId/events"
```

#### Повторить запуск
```powershell
$runId = 'QA-xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx'
Invoke-RestMethod -Method Post -Uri "http://localhost:8080/api/runs/$runId/rerun"
```

#### История и сводка
```powershell
Invoke-RestMethod http://localhost:8080/api/projects/P1/history
Invoke-RestMethod http://localhost:8080/api/projects/P1/summary
```

## 7. Логика проверки (какие данные сравниваются)
Comparator сравнивает ожидания (из scenario, сохраняются до запуска) с фактами (создаются эмуляторами в момент прогона) — независимо, этап за этапом:

| Этап | 	Что проверяется                                                     | 	Пример (S1)      |
|-|----------------------------------------------------------------------|-------------------|
|START | 	interviewUuid и ivId заданы                                         | 	оба сформированы |
|SURVEY_COMPLETED | 	survey_status = completed                                           | 	completed        |
|RETURN_EVENT | 	событие возврата сформировано (или отсутствует по сценарию)	        | сформировано      |
|PARAMS | 	все обязательные параметры присутствуют и корректны | 	ivId есть        |
|TET_STATUS | 	«Тет-о-твет» присвоила ожидаемый статус |	rewarded |                    
|TET_REWARD | 	сумма соответствует правилу (100 при rewarded, 0 при no_reward) |	100 | 
|SCENARIO_EXPECTED_REWARD | 	независимая сверка с scenario.expected_reward |	100 |                   
|DUPLICATE_EVENT | 	повторная передача не обнаружена (для S7) |	— |                         

На каждом шаге фиксируется:
- expected — что ждали;
- actual — что произошло;
- comparison — MATCH / MISMATCH;
- error_description — если MISMATCH, то что именно не так.

Если все этапы MATCH и сценарий не предполагает сбой → qaStatus=SUCCESS.  
Если хоть один MISMATCH или сценарий предполагает сбой (S3–S7) → qaStatus=ERROR, firstErrorStage = первый этап с расхождением (или намеренного сбоя).

## 8. Тестирование

### 8.1. Юнит-тесты
```powershell
mvn test
```

| Тест | Что проверяет |
|---|---|
| s1_success_with_reward | S1 → SUCCESS, reward 100 |
| s2_success_no_reward | S2 → SUCCESS, reward 0 |
| s3_missing_return_event | S3 → ERROR, firstErrorStage=RETURN_EVENT |
| s4_missing_ivid | S4 → ERROR, firstErrorStage=PARAMS |
| s5a_wrong_status | S5a → ERROR, firstErrorStage=TET_STATUS |
| s5b_wrong_amount | S5b → ERROR, firstErrorStage=TET_REWARD |
| s6_emulator_timeout | S6 → ERROR, firstErrorStage=SURVEY_COMPLETED |
| s7_duplicate_return | S7 → ERROR, firstErrorStage=DUPLICATE_EVENT |
| rerun_creates_new_id_and_keeps_history | Повторный запуск даёт новый ID, старый не перезаписывается |
| summary_counts | summary корректно считает total / successful / failed |
| double_run_rejected | Повторный run завершённого запуска → IllegalStateException |

Ожидаемый результат: `Tests run: 11, Failures: 0, Errors: 0`.

### 8.2. Приёмочная проверка (PowerShell)
Требует запущенного сервиса. Проверяет обязательные сценарии S1–S5b через REST API.

```powershell
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force
.\verify-scenarios.ps1
```

Скрипт:
1) запрашивает /api/scenarios;
2) для каждого S1–S5b: создаёт запуск, выполняет, проверяет qaStatus и firstErrorStage;
3) проверяет согласованность сводки (pending=0, successful>=2, failed>=4);
4) проверяет историю (history);
5) проверяет rerun (новый ID, старый сохранён).

При успехе: ALL CHECKS PASSED.

### 8.3. Дополнительные сбои (S6, S7)
```powershell
.\verify-extras.ps1
```

Проверяет:
- S6 → ERROR, firstErrorStage=SURVEY_COMPLETED;
- S7 → ERROR, firstErrorStage=DUPLICATE_EVENT.

При успехе: ALL EXTRA CHECKS PASSED.



### 8.4. Сохранность данных
После перезапуска приложения все запуски, журналы и сводки должны остаться доступными (данные в qa.db, SQLite на диске).

Проверка вручную:

```powershell
# Снимок до перезапуска
Invoke-RestMethod http://localhost:8080/api/projects/P1/history |
ConvertTo-Json -Depth 5 | Set-Content before.json -Encoding UTF8
```

```powershell
# Ctrl+C в консоли сервиса, затем снова:
java -jar target\qa-service.jar
```

```powershell
# Проверка после
$b = Get-Content before.json -Raw | ConvertFrom-Json
$a = Invoke-RestMethod http://localhost:8080/api/projects/P1/history
"before: $($b.Count), after: $($a.Count)"
```
Числа должны совпасть.


### 8.5. Что реализовано / ограничения
Обязательные функции по ТЗ — реализованы полностью:
- создание и повторный запуск сценария;
- два эмулятора (Survey Studio, «Тет-о-твет»);
- пять обязательных сценариев S1–S5b (два варианта S5);
- независимое сравнение ожиданий и фактов (Comparator);
- журнал событий с этапами, ожиданием, фактом и описанием ошибок;
- итоговый статус (SUCCESS/ERROR/PENDING) + firstErrorStage;
- история запусков и сводка по проекту;
- сохранение в реляционной БД (SQLite), данные живут после перезапуска;
- REST API без аутентификации.

Дополнительные задания — реализованы полностью:
- веб-интерфейс (http://localhost:8080/) — выбор сценария, запуск, сводка, история, журнал, повторный запуск; всё через REST API;
- дополнительные сбои — S6 (EMULATOR_TIMEOUT) и S7 (DUPLICATE_RETURN), проверяются через verify-extras.ps1 и видны в UI.