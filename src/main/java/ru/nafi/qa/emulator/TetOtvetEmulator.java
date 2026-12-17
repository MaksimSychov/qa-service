package ru.nafi.qa.emulator;

public class TetOtvetEmulator {

    public void processReturn(EmulatorResult r, String faultType) {
        if (!r.returnEventSent) {
            return;
        }
        if (r.missingIvId) {
            r.finalStatus = null;
            r.rewardAmount = null;
            return;
        }
        if ("completed".equals(r.surveyStatus)) {
            if (r.rewardEligible) {
                r.finalStatus = "rewarded";
                r.rewardAmount = 100;
            } else {
                r.finalStatus = "no_reward";
                r.rewardAmount = 0;
            }
        } else {
            r.finalStatus = "unknown";
            r.rewardAmount = null;
        }

        if ("WRONG_STATUS".equals(faultType)) {
            r.finalStatus = "no_reward";
            r.rewardAmount = 100;
        } else if ("WRONG_AMOUNT".equals(faultType)) {
            r.finalStatus = "rewarded";
            r.rewardAmount = 50;
        }
    }
}