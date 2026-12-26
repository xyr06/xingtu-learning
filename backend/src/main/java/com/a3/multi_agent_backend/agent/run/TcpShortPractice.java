package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.model.dto.ChatSendDTO;
import com.a3.multi_agent_backend.model.dto.MistakeRecordSaveDTO;
import com.a3.multi_agent_backend.model.dto.StudyNoteSaveDTO;
import com.a3.multi_agent_backend.service.DailyPlanProtection;
import com.a3.multi_agent_backend.service.LearningRecordService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.regex.Pattern;

/** The standalone TCP sequence-number exercise is independent of stage tasks. */
@Service
public class TcpShortPractice {
    private static final Pattern OPENING = Pattern.compile(
            "(?is)(?=.*(?:TCP|计网|计算机网络))(?=.*(?:例题|序号|确认号))(?=.*(?:不会|卡住|卡在|不知道))");
    private static final Pattern START = Pattern.compile("^(?:请)?(?:开始练|开始短练|继续练|开始复练)(?:[，,。！!\\s].*|$)");
    private static final Pattern DIFFICULTY = Pattern.compile("序号|确认号|第一步|不知道怎么写|没思路|起步");
    private static final Pattern HINT = Pattern.compile("卡在|卡住|提示|不知道|没想明白|怎么做|怎么开始");
    private static final Pattern ANSWER = Pattern.compile(
            "^(?:(?:我)?(?:算出来|算出|得到|认为|选|填)|(?:正确)?答案)?\\s*(?:是|为|[:：=])?\\s*([0-9]{1,12})"
                    + "\\s*(?:[，,]\\s*(?:对吗|对不对|这样算对吗))?[。.!！?？]?$");
    private static final Pattern SAVE_NOTE = Pattern.compile("^(?:请|帮我|请帮我)?(?:存笔记|保存笔记)[。！!]*$");
    private static final Pattern SAVE_MISTAKE = Pattern.compile("^(?:请|帮我|请帮我)?(?:存错题|保存错题)[。！!]*$");
    private static final Pattern SCHEDULE = Pattern.compile("^(?:请|帮我|请帮我)?(?:安排复练|安排下次复练|保存复练)[。！!]*$");
    private static final String TOPIC = "TCP 序号与确认";
    private static final String QUESTION = "接收方此前的数据均已按顺序收到。本段从序号 1000 开始，携带 100 字节。"
            + "写出接收方期望的下一个字节编号，也就是本段的确认号。";
    private static final String EXPLANATION = "前 100 字节占用序号 1000 至 1099。1099 是最后收到的字节编号；"
            + "确认号表示下一个期望的字节，1000 + 100 = 1100。";
    private final JdbcTemplate jdbc;
    private final LearningRecordService records;

    public TcpShortPractice(JdbcTemplate jdbc, LearningRecordService records) {
        this.jdbc = jdbc;
        this.records = records;
    }

    public boolean handles(String owner, ChatSendDTO request, String text) {
        if (Boolean.TRUE.equals(request.getStartOperation()) || request.getSourceArtifactId() != null
                || request.getEventId() != null && !request.getEventId().isBlank()
                || request.getMode() != null && !request.getMode().isBlank() && !"auto".equals(request.getMode())) return false;
        String session = request.getSessionId();
        var state = session == null || session.isBlank() ? null : find(owner, session);
        return accepts(state, text);
    }

    @Transactional
    public String reply(String owner, String session, String text) {
        if (jdbc.queryForList("SELECT id FROM chat_session WHERE id=? AND user_id=? FOR UPDATE",
                String.class, session, owner).isEmpty()) throw new BusinessException(404, "会话不存在");
        var state = find(owner, session);
        if (!accepts(state, text)) return null;
        if (state == null) {
            jdbc.update("INSERT INTO chat_tcp_practice(session_id,user_id,stage) VALUES(?,?,'DIAGNOSING')", session, owner);
            return "先用一道 10 分钟短练找出卡点。你卡在哪一步？是读完题不知道先写什么，还是拿不准序号和确认号？";
        }
        if (START.matcher(text).find()) {
            setStage(owner, session, "PRACTICING");
            return "现在开始「" + TOPIC + "」短练，约 10 分钟。\n" + QUESTION;
        }
        if ("DIAGNOSING".equals(state.stage())) {
            setStage(owner, session, "READY");
            return "这次先练序号和确认号一起出现时怎么起步。任务是独立算出一次确认号并解释依据，约 10 分钟。回复「开始练」。";
        }
        var answer = ANSWER.matcher(text);
        if (answer.matches()) {
            long actual = Long.parseLong(answer.group(1));
            boolean correct = actual == 1100;
            jdbc.update("""
                    UPDATE chat_tcp_practice SET stage='SCORED', answer=?, wrong_answer=COALESCE(wrong_answer,?)
                    WHERE session_id=? AND user_id=?
                    """, actual, correct ? null : actual, session, owner);
            return (correct ? "答对了，10/10 分。" : "这次得 0 分。你的答案是 " + actual + "。")
                    + EXPLANATION + "\n可以回复「存错题」「存笔记」或「安排复练」。";
        }
        if ("PRACTICING".equals(state.stage()) && HINT.matcher(text).find()) {
            jdbc.update("UPDATE chat_tcp_practice SET hint_used=TRUE WHERE session_id=? AND user_id=?", session, owner);
            return "先把两个量分开：从 1000 起数 100 个字节，最后一个字节的编号是多少？确认号写最后一个字节之后的下一个编号。算好后把答案发给我。";
        }
        if (SAVE_NOTE.matcher(text).matches()) return saveNote(owner, session, state);
        if (SAVE_MISTAKE.matcher(text).matches()) return saveMistake(owner, session, state);
        if (SCHEDULE.matcher(text).matches()) {
            LocalDate date = state.reviewDate() == null ? DailyPlanProtection.today().plusDays(1) : state.reviewDate();
            jdbc.update("UPDATE chat_tcp_practice SET review_date=? WHERE session_id=? AND user_id=?", date, session, owner);
            return "已保存 " + date + " 的 10 分钟 TCP 复练。届时可回到这段对话回复「开始复练」。";
        }
        return "可以回复「存错题」把本次错答放入错题本，回复「存笔记」保存计算方法，或回复「安排复练」保存下次 10 分钟的复练。";
    }

    private boolean accepts(State state, String text) {
        if (state == null) return OPENING.matcher(text).find();
        if (START.matcher(text).find()) return true;
        return switch (state.stage()) {
            case "DIAGNOSING" -> DIFFICULTY.matcher(text).find();
            case "PRACTICING" -> HINT.matcher(text).find() || ANSWER.matcher(text).matches();
            case "SCORED" -> ANSWER.matcher(text).matches() || text.contains("错题") || text.contains("笔记") || text.contains("复练");
            default -> false;
        };
    }

    private String saveNote(String owner, String session, State state) {
        if (state.noteId() == null) {
            var note = new StudyNoteSaveDTO();
            note.setRecordDate(DailyPlanProtection.today());
            note.setTitle(TOPIC);
            note.setContent(EXPLANATION + "本次作答：" + state.answer() + "。");
            var result = records.createStudyNote(note);
            jdbc.update("UPDATE chat_tcp_practice SET note_id=? WHERE session_id=? AND user_id=?",
                    recordedId(result), session, owner);
        }
        return "已将计算方法保存到「我的笔记」。";
    }

    private String saveMistake(String owner, String session, State state) {
        if (state.wrongAnswer() == null) return "这次没有错答需要保存。可以回复「存笔记」记录方法。";
        if (state.mistakeId() == null) {
            var mistake = new MistakeRecordSaveDTO();
            mistake.setRecordDate(DailyPlanProtection.today());
            mistake.setKnowledgePoint(TOPIC);
            mistake.setErrorPoint("本次错答：" + state.wrongAnswer() + "。核对最后收到的字节与下一个期望的字节。");
            mistake.setQuestion(QUESTION);
            mistake.setAnswer("1100");
            mistake.setAnalysis(EXPLANATION);
            var result = records.createMistakeRecord(mistake);
            jdbc.update("UPDATE chat_tcp_practice SET mistake_id=? WHERE session_id=? AND user_id=?",
                    recordedId(result), session, owner);
        }
        return "已将本次错答保存到「错题本」。";
    }

    private void setStage(String owner, String session, String stage) {
        jdbc.update("UPDATE chat_tcp_practice SET stage=? WHERE session_id=? AND user_id=?", stage, session, owner);
    }

    private static String recordedId(java.util.Map<String, Object> row) {
        if (row.get("id") instanceof String id && !id.isBlank()) return id;
        throw new BusinessException(50010, "短练记录保存失败，请重试");
    }

    private State find(String owner, String session) {
        return jdbc.query("""
                SELECT stage, answer, wrong_answer, note_id, mistake_id, review_date
                FROM chat_tcp_practice WHERE session_id=? AND user_id=?
                """, (rs, row) -> new State(rs.getString("stage"), rs.getObject("answer", Long.class),
                rs.getObject("wrong_answer", Long.class), rs.getString("note_id"), rs.getString("mistake_id"),
                rs.getObject("review_date", LocalDate.class)), session, owner).stream().findFirst().orElse(null);
    }

    private record State(String stage, Long answer, Long wrongAnswer, String noteId, String mistakeId, LocalDate reviewDate) {}
}
