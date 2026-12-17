package ru.nafi.qa;

import ru.nafi.qa.db.Database;
import ru.nafi.qa.http.HttpServerApp;

public class App {
    public static void main(String[] args) throws Exception {
        String dbPath = System.getProperty("qa.db", "qa.db");
        Database db = new Database(dbPath);
        db.init();
        int port = Integer.parseInt(System.getProperty("qa.port", "8080"));
        HttpServerApp server = new HttpServerApp(port, db);
        server.start();
        System.out.println("QA service started on http://localhost:" + port);
    }
}