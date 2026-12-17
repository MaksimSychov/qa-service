package ru.nafi.qa.service;

import ru.nafi.qa.model.Scenario;

import java.util.ArrayList;
import java.util.List;

public class Comparator {

    public static class EventCheck {
        public String stage;
        public String expected;
        public String actual;
        public String comparison;
        public String error;
    }

    private static String stageName(String code) {
        return switch (code) {
            case "START" -> "Начало прохождения";
            case "SURVEY_COMPLETED" -> "Опрос завершён";
            case "RETURN_EVENT" -> "Возврат результата";
            case "PARAMS" -> "Параметры сообщения";
            case "TET_STATUS" -> "Статус в Тет-о-твет";
            case "TET_REWARD" -> "Начисление вознаграждения";
            case "TET_PROCESSING" -> "Обработка в Тет-о-твет";
            case "SCENARIO_EXPECTED_REWARD" -> "Сверка с планом";
            case "DUPLICATE_EVENT" -> "Повторная передача";
            default -> code;
        };
    }

    public List<EventCheck> compare(Scenario scenario, ScenarioRunner.Result r) {
        List<EventCheck> checks = new ArrayList<>();

        checks.add(check("START",
                "interviewUuid задан, ivId задан",
                "interviewUuid=" + r.interviewUuid + ", ivId=" + r.ivId,
                r.interviewUuid != null && r.ivId != null));

        if (r.timeout) {
            checks.add(check("SURVEY_COMPLETED",
                    "survey_status=completed",
                    "результат не получен (таймаут Survey Studio)",
                    false));
            return checks;
        }

        checks.add(check("SURVEY_COMPLETED",
                "survey_status=completed",
                "survey_status=" + r.surveyStatus,
                "completed".equals(r.surveyStatus)));

        boolean returnExpected = !"NO_RETURN".equals(scenario.faultType());
        checks.add(check("RETURN_EVENT",
                returnExpected ? "событие возврата сформировано" : "событие возврата отсутствует (сбой сценария)",
                r.returnEventSent ? "сформировано" : "отсутствует",
                returnExpected == r.returnEventSent));

        checks.add(check("PARAMS",
                "ivId присутствует",
                r.missingIvId ? "ivId отсутствует" : "все параметры корректны",
                !r.missingIvId));

        if (!r.returnEventSent) {
            checks.add(check("TET_PROCESSING",
                    "обработка не выполняется (события нет)",
                    r.tetProcessed ? "выполнена" : "не выполнялась",
                    !r.tetProcessed));
            return checks;
        }
        if (r.missingIvId) {
            checks.add(check("TET_PROCESSING",
                    "сообщение отклонено",
                    r.tetProcessed ? "обработано" : "отклонено",
                    !r.tetProcessed));
            return checks;
        }

        String expectedStatus = scenario.rewardEligible() ? "rewarded" : "no_reward";
        int expectedAmount = scenario.rewardEligible() ? 100 : 0;

        checks.add(check("TET_STATUS",
                expectedStatus,
                String.valueOf(r.finalStatus),
                expectedStatus.equals(r.finalStatus)));

        checks.add(check("TET_REWARD",
                String.valueOf(expectedAmount),
                String.valueOf(r.rewardAmount),
                r.rewardAmount != null && r.rewardAmount == expectedAmount));

        checks.add(check("SCENARIO_EXPECTED_REWARD",
                String.valueOf(scenario.expectedReward()),
                String.valueOf(r.rewardAmount),
                r.rewardAmount != null && r.rewardAmount == scenario.expectedReward()));

        if (r.duplicateReturn) {
            checks.add(check("DUPLICATE_EVENT",
                    "повторная передача не обнаружена",
                    r.duplicateDetected ? "повторная передача обнаружена" : "нет",
                    false));
        }

        return checks;
    }

    private EventCheck check(String stage, String expected, String actual, boolean ok) {
        EventCheck c = new EventCheck();
        c.stage = stage;
        c.expected = expected;
        c.actual = actual;
        c.comparison = ok ? "MATCH" : "MISMATCH";
        if (!ok) {
            c.error = "Ожидалось «" + expected + "», получено «" + actual + "»";
        }
        return c;
    }
}