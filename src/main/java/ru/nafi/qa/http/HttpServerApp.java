package ru.nafi.qa.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import ru.nafi.qa.db.Database;
import ru.nafi.qa.model.Dto;
import ru.nafi.qa.service.QaService;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class HttpServerApp {
    private final HttpServer server;
    private final QaService qaService;
    private final String dbPath;

    public HttpServerApp(int port, Database db) throws IOException {
        this.qaService = new QaService(db);
        this.dbPath = System.getProperty("qa.db", "qa.db");
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        registerRoutes();
    }

    public void start() {
        server.start();
    }

    private void registerRoutes() {
        server.createContext("/api/scenarios", this::handleScenarios);
        server.createContext("/api/runs", this::handleRuns);
        server.createContext("/api/projects", this::handleProjects);
        server.createContext("/", this::handleUi);
    }

    private void handleUi(HttpExchange ex) throws IOException {
        String p = ex.getRequestURI().getPath();
        if (!"/".equals(p) && !"/ui".equals(p) && !"/index.html".equals(p)) {
            sendError(ex, 404, "Not found: " + p);
            return;
        }
        byte[] out = UI_HTML.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
        ex.sendResponseHeaders(200, out.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(out); }
    }

    private void handleScenarios(HttpExchange ex) throws IOException {
        try {
            if (!"GET".equals(ex.getRequestMethod())) { sendError(ex, 405, "Method not allowed"); return; }
            List<Map<String, Object>> result = new ArrayList<>();
            try (Connection conn = Database.open(dbPath);
                 PreparedStatement ps = conn.prepareStatement("SELECT * FROM scenario ORDER BY scenario_id");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("scenarioId", rs.getString("scenario_id"));
                    m.put("name", rs.getString("name"));
                    m.put("expectedStatus", rs.getString("expected_status"));
                    m.put("expectedReward", rs.getInt("expected_reward"));
                    m.put("rewardEligible", rs.getInt("reward_eligible") == 1);
                    m.put("faultType", rs.getString("fault_type"));
                    result.add(m);
                }
            }
            sendJson(ex, 200, result);
        } catch (Exception e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private void handleRuns(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();

            if ("/api/runs".equals(path) && "POST".equals(method)) {
                Dto.CreateRunRequest req = readBody(ex, Dto.CreateRunRequest.class);
                if (req.projectId == null || req.projectId.isBlank()
                        || req.scenarioId == null || req.scenarioId.isBlank()
                        || req.profileId == null || req.profileId.isBlank()) {
                    sendError(ex, 400, "projectId, scenarioId, profileId обязательны и не могут быть пустыми");
                    return;
                }
                String qaRunId = qaService.createRun(req);
                Map<String, Object> resp = new LinkedHashMap<>();
                resp.put("qaRunId", qaRunId);
                resp.put("qaStatus", "PENDING");
                sendJson(ex, 201, resp);
                return;
            }

            if (path.startsWith("/api/runs/")) {
                String rest = path.substring("/api/runs/".length());
                String[] parts = rest.split("/");
                String qaRunId = parts[0];

                if (parts.length == 1 && "GET".equals(method)) {
                    Dto.RunResponse r = qaService.getRun(qaRunId);
                    if (r == null) { sendError(ex, 404, "Запуск не найден: " + qaRunId); return; }
                    sendJson(ex, 200, r);
                    return;
                }
                if (parts.length == 2 && "run".equals(parts[1]) && "POST".equals(method)) {
                    try {
                        Dto.RunResponse r = qaService.run(qaRunId);
                        sendJson(ex, 200, r);
                    } catch (IllegalStateException ise) {
                        sendError(ex, 409, ise.getMessage());
                    } catch (IllegalArgumentException iae) {
                        sendError(ex, 404, iae.getMessage());
                    }
                    return;
                }
                if (parts.length == 2 && "events".equals(parts[1]) && "GET".equals(method)) {
                    Dto.RunResponse r = qaService.getRun(qaRunId);
                    if (r == null) { sendError(ex, 404, "Запуск не найден: " + qaRunId); return; }
                    sendJson(ex, 200, r.events);
                    return;
                }
                if (parts.length == 2 && "rerun".equals(parts[1]) && "POST".equals(method)) {
                    Dto.RunResponse old = qaService.getRun(qaRunId);
                    if (old == null) { sendError(ex, 404, "Запуск не найден: " + qaRunId); return; }
                    Dto.CreateRunRequest req = new Dto.CreateRunRequest();
                    req.projectId = old.projectId;
                    req.scenarioId = old.scenarioId;
                    req.profileId = old.profileId;
                    String newId = qaService.createRun(req);
                    Dto.RunResponse r = qaService.run(newId);
                    sendJson(ex, 201, r);
                    return;
                }
            }
            sendError(ex, 404, "Неизвестный маршрут: " + method + " " + path);
        } catch (IllegalArgumentException iae) {
            sendError(ex, 400, iae.getMessage());
        } catch (Exception e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private void handleProjects(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();

            if ("/api/projects".equals(path) && "GET".equals(method)) {
                List<String> projects = new ArrayList<>();
                try (Connection c = Database.open(dbPath);
                     PreparedStatement ps = c.prepareStatement(
                             "SELECT DISTINCT project_id FROM qa_run ORDER BY project_id");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) projects.add(rs.getString("project_id"));
                }
                sendJson(ex, 200, projects);
                return;
            }

            String[] parts = path.split("/");
            if (parts.length == 5 && "projects".equals(parts[2]) && "history".equals(parts[4])) {
                String projectId = parts[3];
                sendJson(ex, 200, qaService.history(projectId));
                return;
            }
            if (parts.length == 5 && "projects".equals(parts[2]) && "summary".equals(parts[4])) {
                String projectId = parts[3];
                sendJson(ex, 200, qaService.summary(projectId));
                return;
            }
            sendError(ex, 404, "Неизвестный маршрут: " + path);
        } catch (Exception e) {
            sendError(ex, 500, e.getMessage());
        }
    }

    private <T> T readBody(HttpExchange ex, Class<T> cls) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] data = in.readAllBytes();
            if (data.length == 0) throw new IllegalArgumentException("Пустое тело запроса");
            return JsonUtil.MAPPER.readValue(data, cls);
        }
    }

    private void sendJson(HttpExchange ex, int code, Object body) throws IOException {
        byte[] out = JsonUtil.MAPPER.writeValueAsBytes(body);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(code, out.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(out); }
    }

    private void sendError(HttpExchange ex, int code, String msg) throws IOException {
        sendJson(ex, code, new Dto.ApiError("error", msg));
    }

    // ---------------- Web UI (single-page, no framework) ----------------
    private static final String UI_HTML = String.join("\n",
            "<!doctype html>",
            "<html lang=\"ru\"><head><meta charset=\"utf-8\">",
            "<title>QA-сервис — панель проверок</title>",
            "<style>",
            "body{font-family:system-ui,Arial,sans-serif;max-width:1200px;margin:24px auto;padding:0 16px;color:#222}",
            "h1{font-size:22px}h2{font-size:18px;margin-top:28px}",
            "button{padding:8px 14px;border:1px solid #555;background:#f6f6f6;cursor:pointer;border-radius:6px}",
            "button:hover{background:#eaeaea}",
            "table{border-collapse:collapse;width:100%;margin-top:8px;font-size:13px}",
            "th,td{border:1px solid #ccc;padding:6px;text-align:left;vertical-align:top}",
            "th{background:#f0f0f0}",
            ".ok{color:#0a7a29;font-weight:600}.err{color:#b30000;font-weight:600}",
            ".muted{color:#666;font-size:12px}",
            "select,input{padding:6px;font-size:14px}",
            ".toolbar{display:flex;gap:10px;align-items:center;flex-wrap:wrap;margin-bottom:12px}",
            ".modal{position:fixed;inset:0;background:rgba(0,0,0,.5);display:none;justify-content:center;align-items:flex-start;padding:40px;z-index:10}",
            ".modal.open{display:flex}",
            ".modal-body{background:#fff;max-width:1100px;width:100%;max-height:80vh;overflow:auto;padding:20px;border-radius:10px}",
            ".badge{display:inline-block;padding:3px 10px;border-radius:12px;font-size:12px;font-weight:600;letter-spacing:.2px}",
            ".badge.ok{background:#198754;color:#fff}",
            ".badge.err{background:#dc3545;color:#fff}",
            ".badge.warn{background:#f0ad4e;color:#1a1a1a}",
            ".meta p{margin:4px 0}",
            "</style></head><body>",
            "<h1>QA-сервис — панель проверок</h1>",
            "<div class=\"toolbar\">",
            "  <label>Проект: <input id=\"project\" value=\"P1\" size=\"10\" list=\"project-list\"",
            "      onchange=\"onProjectChange()\" onblur=\"onProjectChange()\"",
            "      onkeydown=\"if(event.key==='Enter'){event.preventDefault();onProjectChange();}\"/></label>",
            "  <datalist id=\"project-list\"></datalist>",
            "  <label>Профиль: <input id=\"profile\" value=\"PR1\" size=\"6\"/></label>",
            "  <label>Сценарий: <select id=\"scenario\"></select></label>",
            "  <button onclick=\"runScenario()\">Создать и запустить</button>",
            "  <button onclick=\"loadAll()\">Обновить</button>",
            "</div>",
            "<h2>Сводка по проекту</h2><div id=\"summary\">Загрузка...</div>",
            "<h2>История запусков</h2><div id=\"history\">Загрузка...</div>",
            "<div class=\"modal\" id=\"modal\"><div class=\"modal-body\">",
            "  <button onclick=\"closeModal()\" style=\"float:right\">Закрыть</button>",
            "  <div id=\"modal-content\"></div>",
            "</div></div>",
            "<script>",
            "const $=id=>document.getElementById(id);",
            "let currentProject='P1';",
            "const STAGE={START:'Начало прохождения',SURVEY_COMPLETED:'Опрос завершён',RETURN_EVENT:'Возврат результата',PARAMS:'Параметры сообщения',TET_STATUS:'Статус в Тет-о-твет',TET_REWARD:'Начисление вознаграждения',TET_PROCESSING:'Обработка в Тет-о-твет',SCENARIO_EXPECTED_REWARD:'Сверка с планом',DUPLICATE_EVENT:'Повторная передача'};",
            "const SRC={QA_SERVICE:'QA-сервис',SURVEY_STUDIO:'Survey Studio',TET_OTVET:'Тет-о-твет'};",
            "const QS={SUCCESS:'Успешно',ERROR:'Ошибка',PENDING:'Ожидает проверки'};",
            "function tStage(s){return STAGE[s]||s}",
            "function tSrc(s){return SRC[s]||s}",
            "function tQs(s){return QS[s]||s}",
            "function fmt(iso){if(!iso)return '-';try{const d=new Date(iso);return d.toLocaleString('ru-RU',{year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit'})}catch(e){return iso}}",
            "async function api(path,opts){const r=await fetch(path,opts);const t=await r.text();try{return JSON.parse(t)}catch(e){return {error:t}}}",
            "async function loadScenarios(){",
            "  const list=await api('/api/scenarios');const sel=$('scenario');sel.innerHTML='';",
            "  list.forEach(s=>{const o=document.createElement('option');o.value=s.scenarioId;o.textContent=s.scenarioId+' — '+s.name;sel.appendChild(o)});",
            "}",
            "async function loadProjects(){",
            "  const list=await api('/api/projects');",
            "  const dl=$('project-list');dl.innerHTML='';",
            "  if(!Array.isArray(list))return;",
            "  list.forEach(p=>{const o=document.createElement('option');o.value=p;dl.appendChild(o)});",
            "}",
            "function onProjectChange(){",
            "  const raw=$('project').value.trim();",
            "  if(raw===''){",
            "    $('project').value=currentProject;",
            "    return;",
            "  }",
            "  currentProject=raw;",
            "  refreshSummaryAndHistory();",
            "}",
            "async function refreshSummaryAndHistory(){",
            "  await loadSummary();",
            "  await loadHistory();",
            "}",
            "async function loadAll(){",
            "  const raw=$('project').value.trim();",
            "  if(raw!==''){ currentProject=raw; } else { $('project').value=currentProject; }",
            "  await loadProjects();",
            "  await loadSummary();",
            "  await loadHistory();",
            "}",
            "async function loadSummary(){",
            "  const p=currentProject;const s=await api('/api/projects/'+encodeURIComponent(p)+'/summary');",
            "  const el=$('summary');if(s.error){el.innerHTML='<span class=err>'+s.error+'</span>';return}",
            "  let html='<table><tr><th>Всего запусков</th><th>Успешных</th><th>С ошибками</th><th>Незавершённых</th></tr>';",
            "  html+='<tr><td>'+s.total+'</td><td class=ok>'+s.successful+'</td><td class=err>'+s.failed+'</td><td>'+s.pending+'</td></tr></table>';",
            "  if(s.errors&&s.errors.length){",
            "    html+='<h3>Обнаруженные ошибки</h3><ul>';",
            "    s.errors.forEach(e=>{",
            "      const badgeCls=e.isExpected?'warn':'err';",
            "      const badgeText=e.isExpected?'Ожидаемый сбой':tStage(e.stage);",
            "      html+='<li><span class=\"badge '+badgeCls+'\">'+badgeText+'</span> '+(e.qaRunId?'<span class=muted>['+e.qaRunId+']</span> ':'')+e.description+'</li>';",
            "    });",
            "    html+='</ul>';",
            "  }",
            "  el.innerHTML=html;",
            "}",
            "async function loadHistory(){",
            "  const p=currentProject;const h=await api('/api/projects/'+encodeURIComponent(p)+'/history');",
            "  const el=$('history');if(h.error){el.innerHTML='<span class=err>'+h.error+'</span>';return}",
            "  let html='<table><tr><th>QA_Run_ID</th><th>Сценарий</th><th>Итог</th><th>Первый сбой на этапе</th><th></th></tr>';",
            "  h.slice().reverse().forEach(r=>{",
            "    const cls=r.qaStatus==='SUCCESS'?'ok':'err';",
            "    html+='<tr><td>'+r.qaRunId+'</td><td>'+r.scenarioId+'</td><td class='+cls+'>'+tQs(r.qaStatus)+'</td><td>'+(r.firstErrorStage?tStage(r.firstErrorStage):'—')+'</td><td><button onclick=\"showRun(\\''+r.qaRunId+'\\')\">Журнал</button> <button onclick=\"rerun(\\''+r.qaRunId+'\\')\">Повторить</button></td></tr>';",
            "  });",
            "  el.innerHTML=html+'</table>';",
            "}",
            "async function runScenario(){",
            "  const p=$('project').value.trim();",
            "  const prof=$('profile').value.trim();",
            "  const sc=$('scenario').value;",
            "  if(!p){alert('Укажите проект (например, P1)');$('project').focus();return}",
            "  if(!prof){alert('Укажите профиль (например, PR1)');$('profile').focus();return}",
            "  if(!sc){alert('Выберите сценарий');return}",
            "  currentProject=p;",
            "  const created=await api('/api/runs',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({projectId:p,scenarioId:sc,profileId:prof})});",
            "  if(created.error){alert(created.error);return}",
            "  const run=await api('/api/runs/'+created.qaRunId+'/run',{method:'POST'});",
            "  if(run.error){alert(run.error);return}",
            "  await loadAll();showRun(run.qaRunId);",
            "}",
            "async function rerun(id){const r=await api('/api/runs/'+id+'/rerun',{method:'POST'});if(r.error){alert(r.error);return}await loadAll();showRun(r.qaRunId)}",
            "async function showRun(id){",
            "  const r=await api('/api/runs/'+id);const el=$('modal-content');",
            "  if(r.error){el.innerHTML='<span class=err>'+r.error+'</span>';$('modal').classList.add('open');return}",
            "  const statusCls=r.qaStatus==='SUCCESS'?'ok':'err';",
            "  let html='<h2>'+r.qaRunId+' ('+r.scenarioId+')</h2>';",
            "  html+='<div class=\"meta\">';",
            "  html+='<p><b>Итог:</b> <span class=\"badge '+statusCls+'\">'+tQs(r.qaStatus)+'</span></p>';",
            "  html+='<p><b>Первый сбой на этапе:</b> '+(r.firstErrorStage?tStage(r.firstErrorStage):'—')+'</p>';",
            "  html+='<p><b>Ожидаемое вознаграждение:</b> '+r.expectedReward+'</p>';",
            "  html+='<p class=muted>interviewUuid: '+r.interviewUuid+'<br/>ivId: '+r.ivId+'</p>';",
            "  html+='</div>';",
            "  html+='<table><tr><th>Шаг</th><th>Время</th><th>Этап проверки</th><th>Источник</th><th>Результат</th><th>Ожидалось</th><th>Фактически</th></tr>';",
            "  r.events.forEach(e=>{",
            "    const cmpHtml=e.comparison==='MATCH'?'<span class=\"badge ok\">Совпало</span>':'<span class=\"badge err\">Ошибка</span>';",
            "    html+='<tr><td>'+e.seqNo+'</td><td>'+fmt(e.eventTime)+'</td><td>'+tStage(e.stage)+'</td><td>'+tSrc(e.source)+'</td><td>'+cmpHtml+'</td><td>'+e.expected+'</td><td>'+e.actual+'</td></tr>';",
            "  });",
            "  el.innerHTML=html+'</table>';$('modal').classList.add('open');",
            "}",
            "function closeModal(){$('modal').classList.remove('open')}",
            "(async()=>{await loadScenarios();await loadAll();})();",
            "</script></body></html>"
    );
}