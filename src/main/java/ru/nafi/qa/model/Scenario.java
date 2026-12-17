package ru.nafi.qa.model;

public record Scenario(
        String scenarioId,
        String name,
        String expectedStatus,
        int expectedReward,
        boolean rewardEligible,
        String faultType,
        String description) {
}