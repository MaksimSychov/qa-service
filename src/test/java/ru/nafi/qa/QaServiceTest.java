package ru.nafi.qa;

import org.junit.jupiter.api.*;
import ru.nafi.qa.db.Database;
import ru.nafi.qa.model.Dto;
import ru.nafi.qa.service.QaService;

import java.io.File;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

public class QaServiceTest {

    private QaService service;
    private static final String DB = "target/test-qa.db";

    @BeforeEach
    void setup() throws SQLException {
        File f = new File(DB);
        if (f.exists()) f.delete();
        Database db = new Database(DB);
        db.init();
        service = new QaService(db);
    }

    private Dto.RunResponse runScenario(String scenarioId) throws SQLException {
        Dto.CreateRunRequest req = new Dto.CreateRunRequest();
        req.projectId = "P1";
        req.scenarioId = scenarioId;
        req.profileId = "PR1";
        String id = service.createRun(req);
        return service.run(id);
    }

    @Test
    void s1_success_with_reward() throws SQLException {
        var r = runScenario("S1");
        assertEquals("SUCCESS", r.qaStatus);
        assertNull(r.firstErrorStage);
        assertEquals(100, r.expectedReward);
    }

    @Test
    void s2_success_no_reward() throws SQLException {
        var r = runScenario("S2");
        assertEquals("SUCCESS", r.qaStatus);
        assertEquals(0, r.expectedReward);
    }

    @Test
    void s3_missing_return_event() throws SQLException {
        var r = runScenario("S3");
        assertEquals("ERROR", r.qaStatus);
        assertEquals("RETURN_EVENT", r.firstErrorStage);
    }

    @Test
    void s4_missing_ivid() throws SQLException {
        var r = runScenario("S4");
        assertEquals("ERROR", r.qaStatus);
        assertEquals("PARAMS", r.firstErrorStage);
    }

    @Test
    void s5a_wrong_status() throws SQLException {
        var r = runScenario("S5a");
        assertEquals("ERROR", r.qaStatus);
        assertEquals("TET_STATUS", r.firstErrorStage);
    }

    @Test
    void s5b_wrong_amount() throws SQLException {
        var r = runScenario("S5b");
        assertEquals("ERROR", r.qaStatus);
        assertTrue("TET_REWARD".equals(r.firstErrorStage) || "SCENARIO_EXPECTED_REWARD".equals(r.firstErrorStage));
    }

    @Test
    void s6_emulator_timeout() throws SQLException {
        var r = runScenario("S6");
        assertEquals("ERROR", r.qaStatus);
        assertEquals("SURVEY_COMPLETED", r.firstErrorStage);
    }

    @Test
    void s7_duplicate_return() throws SQLException {
        var r = runScenario("S7");
        assertEquals("ERROR", r.qaStatus);
        assertEquals("DUPLICATE_EVENT", r.firstErrorStage);
    }

    @Test
    void rerun_creates_new_id_and_keeps_history() throws SQLException {
        var r1 = runScenario("S1");
        Dto.CreateRunRequest req = new Dto.CreateRunRequest();
        req.projectId = "P1"; req.scenarioId = "S1"; req.profileId = "PR1";
        String id2 = service.createRun(req);
        var r2 = service.run(id2);
        assertNotEquals(r1.qaRunId, r2.qaRunId);
        var hist = service.history("P1");
        assertEquals(2, hist.size());
    }

    @Test
    void summary_counts() throws SQLException {
        runScenario("S1");
        runScenario("S2");
        runScenario("S3");
        var s = service.summary("P1");
        assertEquals(3, s.total);
        assertEquals(2, s.successful);
        assertEquals(1, s.failed);
    }

    @Test
    void double_run_rejected() throws SQLException {
        Dto.CreateRunRequest req = new Dto.CreateRunRequest();
        req.projectId = "P1"; req.scenarioId = "S1"; req.profileId = "PR1";
        String id = service.createRun(req);
        service.run(id);
        assertThrows(IllegalStateException.class, () -> service.run(id));
    }
}