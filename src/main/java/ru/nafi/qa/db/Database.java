package ru.nafi.qa.db;

import java.sql.*;

public class Database {
    private final String url;

    public Database(String path) {
        this.url = "jdbc:sqlite:" + path;
    }

    public Connection connect() throws SQLException {
        Connection c = DriverManager.getConnection(url);
        c.setAutoCommit(true);
        return c;
    }

    public static Connection open(String path) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + path);
    }

    public void init() throws SQLException {
        try (Connection c = connect(); Statement s = c.createStatement()) {
            s.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS scenario (" +
                            "  scenario_id TEXT PRIMARY KEY," +
                            "  name TEXT NOT NULL," +
                            "  expected_status TEXT NOT NULL," +
                            "  expected_reward INTEGER NOT NULL," +
                            "  reward_eligible INTEGER NOT NULL," +
                            "  fault_type TEXT," +
                            "  description TEXT)");
            s.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS profile (" +
                            "  profile_id TEXT PRIMARY KEY," +
                            "  description TEXT)");
            s.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS qa_run (" +
                            "  qa_run_id TEXT PRIMARY KEY," +
                            "  project_id TEXT NOT NULL," +
                            "  scenario_id TEXT NOT NULL," +
                            "  profile_id TEXT NOT NULL," +
                            "  expected_status TEXT NOT NULL," +
                            "  expected_reward INTEGER NOT NULL," +
                            "  fault_type TEXT," +
                            "  interview_uuid TEXT," +
                            "  iv_id TEXT," +
                            "  qa_status TEXT NOT NULL," +
                            "  first_error_stage TEXT," +
                            "  created_at TEXT NOT NULL," +
                            "  finished_at TEXT," +
                            "  FOREIGN KEY (scenario_id) REFERENCES scenario(scenario_id)," +
                            "  FOREIGN KEY (profile_id) REFERENCES profile(profile_id))");
            s.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS qa_event (" +
                            "  event_id INTEGER PRIMARY KEY AUTOINCREMENT," +
                            "  qa_run_id TEXT NOT NULL," +
                            "  seq_no INTEGER NOT NULL," +
                            "  event_time TEXT NOT NULL," +
                            "  stage TEXT NOT NULL," +
                            "  source TEXT NOT NULL," +
                            "  project_id TEXT," +
                            "  interview_uuid TEXT," +
                            "  iv_id TEXT," +
                            "  expected TEXT," +
                            "  actual TEXT," +
                            "  comparison TEXT NOT NULL," +
                            "  error_description TEXT," +
                            "  FOREIGN KEY (qa_run_id) REFERENCES qa_run(qa_run_id))");
            seedScenarios(c);
            seedProfiles(c);
        }
    }

    private void seedScenarios(Connection c) throws SQLException {
        String[][] rows = {
                {"S1","Успех с вознаграждением","SUCCESS","100","true",null},
                {"S2","Успех без вознаграждения","SUCCESS","0","false",null},
                {"S3","Нет события возврата","ERROR","100","true","NO_RETURN"},
                {"S4","Отсутствует обязательный параметр (ivId)","ERROR","100","true","MISSING_IVID"},
                {"S5a","Неверный статус","ERROR","100","true","WRONG_STATUS"},
                {"S5b","Неверная сумма","ERROR","100","true","WRONG_AMOUNT"},
                {"S6","Таймаут (Survey Studio не отвечает)","ERROR","100","true","EMULATOR_TIMEOUT"},
                {"S7","Повторная передача события","ERROR","100","true","DUPLICATE_RETURN"}
        };
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO scenario(scenario_id,name,expected_status,expected_reward,reward_eligible,fault_type,description) VALUES (?,?,?,?,?,?,?) " +
                        "ON CONFLICT(scenario_id) DO UPDATE SET name=excluded.name, expected_status=excluded.expected_status, " +
                        "expected_reward=excluded.expected_reward, reward_eligible=excluded.reward_eligible, " +
                        "fault_type=excluded.fault_type, description=excluded.description")) {
            for (String[] r : rows) {
                ps.setString(1, r[0]);
                ps.setString(2, r[1]);
                ps.setString(3, r[2]);
                ps.setInt(4, Integer.parseInt(r[3]));
                ps.setInt(5, "true".equals(r[4]) ? 1 : 0);
                if (r[5] == null) ps.setNull(6, Types.VARCHAR); else ps.setString(6, r[5]);
                ps.setString(7, r[1]);
                ps.executeUpdate();
            }
        }
    }

    private void seedProfiles(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO profile(profile_id, description) VALUES (?, ?) " +
                        "ON CONFLICT(profile_id) DO UPDATE SET description=excluded.description")) {
            ps.setString(1, "PR1");
            ps.setString(2, "Синтетический респондент");
            ps.executeUpdate();
        }
    }
}