package ru.nafi.qa.service;

import ru.nafi.qa.emulator.*;
import ru.nafi.qa.model.Scenario;

import java.util.UUID;

public class ScenarioRunner {

    private final SurveyStudioEmulator survey = new SurveyStudioEmulator();
    private final TetOtvetEmulator tet = new TetOtvetEmulator();

    public Result run(Scenario scenario) {
        Result res = new Result();
        res.interviewUuid = "int-" + UUID.randomUUID();

        EmulatorResult er = survey.completeSurvey(res.interviewUuid, scenario.rewardEligible(), scenario.faultType());
        res.ivId = er.ivId;
        res.timeout = er.timeout;
        res.duplicateReturn = er.duplicateReturn;

        if (er.timeout) {
            res.surveyStatus = null;
            res.rewardEligible = er.rewardEligible;
            res.returnEventSent = false;
            res.missingIvId = false;
            res.tetProcessed = false;
            res.finalStatus = null;
            res.rewardAmount = null;
            return res;
        }

        res.surveyStatus = er.surveyStatus;
        res.rewardEligible = er.rewardEligible;
        res.returnEventSent = er.returnEventSent;
        res.missingIvId = er.missingIvId;

        if (er.returnEventSent) {
            tet.processReturn(er, scenario.faultType());
            res.tetProcessed = er.finalStatus != null;
            res.finalStatus = er.finalStatus;
            res.rewardAmount = er.rewardAmount;

            if (er.duplicateReturn) {
                res.duplicateDetected = true;
            }
        } else {
            res.tetProcessed = false;
            res.finalStatus = null;
            res.rewardAmount = null;
        }
        return res;
    }

    public static class Result {
        public String interviewUuid;
        public String ivId;
        public String surveyStatus;
        public boolean rewardEligible;
        public boolean returnEventSent;
        public boolean missingIvId;
        public boolean timeout;
        public boolean duplicateReturn;
        public boolean duplicateDetected;
        public boolean tetProcessed;
        public String finalStatus;
        public Integer rewardAmount;
    }
}