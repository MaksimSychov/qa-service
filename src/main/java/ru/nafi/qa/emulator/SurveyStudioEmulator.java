package ru.nafi.qa.emulator;

import java.util.UUID;

public class SurveyStudioEmulator {

    public EmulatorResult completeSurvey(String interviewUuid, boolean rewardEligible, String faultType) {
        EmulatorResult r = new EmulatorResult();
        r.interviewUuid = interviewUuid;
        r.ivId = "iv-" + UUID.randomUUID();
        r.surveyStatus = "completed";
        r.rewardEligible = rewardEligible;
        r.returnEventSent = !"NO_RETURN".equals(faultType);
        r.missingIvId = "MISSING_IVID".equals(faultType);
        r.timeout = "EMULATOR_TIMEOUT".equals(faultType);
        r.duplicateReturn = "DUPLICATE_RETURN".equals(faultType);
        return r;
    }
}