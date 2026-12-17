package ru.nafi.qa.service;

import ru.nafi.qa.db.Database;
import ru.nafi.qa.model.*;

import java.sql.*;
import java.time.Instant;
import java.util.*;

public class QaService {
    private final Database db;
    private final ScenarioRunner runner = new ScenarioRunner();
    private final Comparator comparator = new Comparator();

    public QaService(Database db) { this.db = db; }

    public Scenario findScenario(String id) throws SQLException {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement("SELECT * FROM scenario WHERE scenario_id=?")) {
            ps.setString(1, id);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) return null;
            return new Scenario(
                    rs.getString("scenario_id"),
                    rs.getString("name"),
                    rs.getString("expected_status"),
                    rs.getInt("expected_reward"),
                    rs.getInt("reward_eligible") == 1,
                    rs.getString("fault_type"),
                    rs.getString("description")
            );
        }
    }

    public boolean profileExists(String id) throws SQLException {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement("SELECT 1 FROM profile WHERE profile_id=?")) {
            ps.setString(1, id);
            return ps.executeQuery().next();
        }
    }

    public String createRun(Dto.CreateRunRequest req) throws SQLException {
        Scenario s = findScenario(req.scenarioId);
        if (s == null) throw new IllegalArgumentException("Сценарий не найден: " + req.scenarioId);
        if (!profileExists(req.profileId)) throw new IllegalArgumentException("Профиль не найден: " + req.profileId);

        String qaRunId = "QA-" + UUID.randomUUID();
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO qa_run(qa_run_id,project_id,scenario_id,profile_id,expected_status,expected_reward," +
                             "fault_type,qa_status,created_at) VALUES (?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, qaRunId);
            ps.setString(2, req.projectId);
            ps.setString(3, s.scenarioId());
            ps.setString(4, req.profileId);
            ps.setString(5, s.expectedStatus());
            ps.setInt(6, s.expectedReward());
            if (s.faultType() == null) ps.setNull(7, Types.VARCHAR); else ps.setString(7, s.faultType());
            ps.setString(8, "PENDING");
            ps.setString(9, Instant.now().toString());
            ps.executeUpdate();
        }
        return qaRunId;
    }

    public Dto.RunResponse run(String qaRunId) throws SQLException {
        QaRun run = loadRun(qaRunId);
        if (run == null) throw new IllegalArgumentException("Запуск не найден: " + qaRunId);
        if (!"PENDING".equals(run.qaStatus)) {
            throw new IllegalStateException("Запуск уже выполнен: " + qaRunId);
        }
        Scenario scenario = findScenario(run.scenarioId);

        ScenarioRunner.Result result = runner.run(scenario);

        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE qa_run SET interview_uuid=?, iv_id=? WHERE qa_run_id=?")) {
            ps.setString(1, result.interviewUuid);
            ps.setString(2, result.ivId);
            ps.setString(3, qaRunId);
            ps.executeUpdate();
        }

        List<Comparator.EventCheck> checks = comparator.compare(scenario, result);

        int seq = 1;
        String firstErrorStage = null;
        String finalQaStatus = "SUCCESS";

        try (Connection c = db.connect()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO qa_event(qa_run_id,seq_no,event_time,stage,source,project_id,interview_uuid,iv_id," +
                            "expected,actual,comparison,error_description) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {

                for (Comparator.EventCheck ch : checks) {
                    String source = sourceOf(ch.stage);
                    ps.setString(1, qaRunId);
                    ps.setInt(2, seq++);
                    ps.setString(3, Instant.now().toString());
                    ps.setString(4, ch.stage);
                    ps.setString(5, source);
                    ps.setString(6, run.projectId);
                    ps.setString(7, result.interviewUuid);
                    ps.setString(8, result.ivId);
                    ps.setString(9, ch.expected);
                    ps.setString(10, ch.actual);
                    ps.setString(11, ch.comparison);
                    ps.setString(12, ch.error);
                    ps.executeUpdate();

                    if ("MISMATCH".equals(ch.comparison)) {
                        finalQaStatus = "ERROR";
                        if (firstErrorStage == null) firstErrorStage = ch.stage;
                    }
                }
            }

            if (!result.returnEventSent || result.missingIvId || result.timeout || result.duplicateDetected) {
                finalQaStatus = "ERROR";
                if (firstErrorStage == null) {
                    if (result.timeout)               firstErrorStage = "SURVEY_COMPLETED";
                    else if (result.duplicateDetected) firstErrorStage = "DUPLICATE_EVENT";
                    else if (!result.returnEventSent)  firstErrorStage = "RETURN_EVENT";
                    else                               firstErrorStage = "PARAMS";
                }
            }

            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE qa_run SET qa_status=?, first_error_stage=?, finished_at=? WHERE qa_run_id=?")) {
                ps.setString(1, finalQaStatus);
                ps.setString(2, firstErrorStage);
                ps.setString(3, Instant.now().toString());
                ps.setString(4, qaRunId);
                ps.executeUpdate();
            }
            c.commit();
        }
        return getRun(qaRunId);
    }

    private String sourceOf(String stage) {
        return switch (stage) {
            case "SURVEY_COMPLETED" -> "SURVEY_STUDIO";
            case "RETURN_EVENT", "PARAMS" -> "SURVEY_STUDIO";
            case "TET_STATUS", "TET_REWARD", "TET_PROCESSING" -> "TET_OTVET";
            case "DUPLICATE_EVENT" -> "TET_OTVET";
            case "SCENARIO_EXPECTED_REWARD" -> "QA_SERVICE";
            default -> "QA_SERVICE";
        };
    }

    public QaRun loadRun(String qaRunId) throws SQLException {
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement("SELECT * FROM qa_run WHERE qa_run_id=?")) {
            ps.setString(1, qaRunId);
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) return null;
            QaRun r = new QaRun();
            r.qaRunId = rs.getString("qa_run_id");
            r.projectId = rs.getString("project_id");
            r.scenarioId = rs.getString("scenario_id");
            r.profileId = rs.getString("profile_id");
            r.expectedStatus = rs.getString("expected_status");
            r.expectedReward = rs.getInt("expected_reward");
            r.faultType = rs.getString("fault_type");
            r.interviewUuid = rs.getString("interview_uuid");
            r.ivId = rs.getString("iv_id");
            r.qaStatus = rs.getString("qa_status");
            r.firstErrorStage = rs.getString("first_error_stage");
            r.createdAt = rs.getString("created_at");
            r.finishedAt = rs.getString("finished_at");
            return r;
        }
    }

    public Dto.RunResponse getRun(String qaRunId) throws SQLException {
        QaRun r = loadRun(qaRunId);
        if (r == null) return null;
        Dto.RunResponse dto = new Dto.RunResponse();
        dto.qaRunId = r.qaRunId;
        dto.projectId = r.projectId;
        dto.scenarioId = r.scenarioId;
        dto.profileId = r.profileId;
        dto.expectedStatus = r.expectedStatus;
        dto.expectedReward = r.expectedReward;
        dto.qaStatus = r.qaStatus;
        dto.firstErrorStage = r.firstErrorStage;
        dto.interviewUuid = r.interviewUuid;
        dto.ivId = r.ivId;
        dto.createdAt = r.createdAt;
        dto.finishedAt = r.finishedAt;
        dto.events = new ArrayList<>();
        dto.errors = new ArrayList<>();

        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT * FROM qa_event WHERE qa_run_id=? ORDER BY seq_no")) {
            ps.setString(1, qaRunId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Dto.EventDto e = new Dto.EventDto();
                e.eventId = rs.getLong("event_id");
                e.seqNo = rs.getInt("seq_no");
                e.eventTime = rs.getString("event_time");
                e.stage = rs.getString("stage");
                e.source = rs.getString("source");
                e.projectId = rs.getString("project_id");
                e.interviewUuid = rs.getString("interview_uuid");
                e.ivId = rs.getString("iv_id");
                e.expected = rs.getString("expected");
                e.actual = rs.getString("actual");
                e.comparison = rs.getString("comparison");
                e.errorDescription = rs.getString("error_description");
                dto.events.add(e);
                if ("MISMATCH".equals(e.comparison)) {
                    Dto.ErrorDto err = new Dto.ErrorDto();
                    err.qaRunId = r.qaRunId;
                    err.stage = e.stage;
                    err.description = e.errorDescription;
                    err.isExpected = false;
                    dto.errors.add(err);
                }
            }
        }
        return dto;
    }

    public List<Dto.RunShort> history(String projectId) throws SQLException {
        List<Dto.RunShort> out = new ArrayList<>();
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT * FROM qa_run WHERE project_id=? ORDER BY created_at")) {
            ps.setString(1, projectId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Dto.RunShort s = new Dto.RunShort();
                s.qaRunId = rs.getString("qa_run_id");
                s.scenarioId = rs.getString("scenario_id");
                s.qaStatus = rs.getString("qa_status");
                s.firstErrorStage = rs.getString("first_error_stage");
                s.createdAt = rs.getString("created_at");
                s.finishedAt = rs.getString("finished_at");
                out.add(s);
            }
        }
        return out;
    }

    public Dto.Summary summary(String projectId) throws SQLException {
        Dto.Summary s = new Dto.Summary();
        s.projectId = projectId;
        s.errors = new ArrayList<>();
        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT qa_status, COUNT(*) c FROM qa_run WHERE project_id=? GROUP BY qa_status")) {
            ps.setString(1, projectId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                String st = rs.getString("qa_status");
                int cnt = rs.getInt("c");
                switch (st) {
                    case "SUCCESS" -> s.successful = cnt;
                    case "ERROR" -> s.failed = cnt;
                    case "PENDING" -> s.pending = cnt;
                }
                s.total += cnt;
            }
        }

        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT r.qa_run_id, e.stage, e.error_description FROM qa_event e " +
                             "JOIN qa_run r ON r.qa_run_id=e.qa_run_id " +
                             "WHERE r.project_id=? AND e.comparison = ? " +
                             "ORDER BY r.created_at, e.seq_no")) {
            ps.setString(1, projectId);
            ps.setString(2, "MISMATCH");
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Dto.ErrorDto e = new Dto.ErrorDto();
                e.qaRunId = rs.getString("qa_run_id");
                e.stage = rs.getString("stage");
                e.description = rs.getString("error_description");
                e.isExpected = false;
                s.errors.add(e);
            }
        }

        try (Connection c = db.connect();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT r.qa_run_id, r.first_error_stage, r.scenario_id " +
                             "FROM qa_run r " +
                             "WHERE r.project_id=? AND r.qa_status = 'ERROR' " +
                             "  AND NOT EXISTS (SELECT 1 FROM qa_event e " +
                             "                  WHERE e.qa_run_id = r.qa_run_id AND e.comparison = 'MISMATCH') " +
                             "ORDER BY r.created_at")) {
            ps.setString(1, projectId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Dto.ErrorDto e = new Dto.ErrorDto();
                e.qaRunId = rs.getString("qa_run_id");
                e.stage = rs.getString("first_error_stage");
                e.description = "Сценарий " + rs.getString("scenario_id") +
                        " проверяет намеренный сбой: все этапы отработали корректно, " +
                        "расхождений в журнале нет";
                e.isExpected = true;
                s.errors.add(e);
            }
        }

        return s;
    }
}