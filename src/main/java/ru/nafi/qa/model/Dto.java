package ru.nafi.qa.model;

import java.util.List;

public class Dto {
    public static class CreateRunRequest {
        public String projectId;
        public String scenarioId;
        public String profileId;
    }

    public static class RunResponse {
        public String qaRunId;
        public String qaStatus;
        public String firstErrorStage;
        public String expectedStatus;
        public int expectedReward;
        public String scenarioId;
        public String profileId;
        public String projectId;
        public String interviewUuid;
        public String ivId;
        public String createdAt;
        public String finishedAt;
        public List<EventDto> events;
        public List<ErrorDto> errors;
    }

    public static class EventDto {
        public long eventId;
        public int seqNo;
        public String eventTime;
        public String stage;
        public String source;
        public String projectId;
        public String interviewUuid;
        public String ivId;
        public String expected;
        public String actual;
        public String comparison;
        public String errorDescription;
    }

    public static class ErrorDto {
        public String qaRunId;
        public String stage;
        public String description;
        public boolean isExpected;
    }

    public static class RunShort {
        public String qaRunId;
        public String scenarioId;
        public String qaStatus;
        public String firstErrorStage;
        public String createdAt;
        public String finishedAt;
    }

    public static class Summary {
        public String projectId;
        public int total;
        public int successful;
        public int failed;
        public int pending;
        public List<ErrorDto> errors;
    }

    public static class ApiError {
        public String error;
        public String message;
        public ApiError() {}
        public ApiError(String error, String message) { this.error = error; this.message = message; }
    }
}