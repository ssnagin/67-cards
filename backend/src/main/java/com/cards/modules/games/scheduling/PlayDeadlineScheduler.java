package com.cards.modules.games.scheduling;

import com.cards.modules.games.engine.PlayService;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Recover overdue rounds after restart even when nobody is currently polling. */
@Component
public class PlayDeadlineScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(PlayDeadlineScheduler.class);
    private final JdbcTemplate db;
    private final PlayService play;
    private final ConcurrentHashMap<UUID, Long> retryAfter = new ConcurrentHashMap<>();
    private int offset;
    public PlayDeadlineScheduler(JdbcTemplate db, PlayService play) { this.db = db; this.play = play; }
    @Scheduled(fixedDelay = 1000)
    public void processDueRounds() {
        var sessions = db.query("SELECT r.session_id FROM game_rounds r JOIN game_sessions s ON s.id=r.session_id WHERE ((r.phase='OPEN' AND r.deadline <= clock_timestamp()) OR (r.phase='PREPARING' AND r.opened_at <= clock_timestamp()) OR (r.phase='RESULT' AND r.question_id IS NOT NULL AND EXISTS (SELECT 1 FROM event_version_stages st WHERE st.id=r.stage_id AND st.type='QUIZ') AND s.auto_advance_seconds IS NOT NULL AND r.result_at + s.auto_advance_seconds * interval '1 second' <= clock_timestamp())) AND s.status='RUNNING' AND NOT EXISTS (SELECT 1 FROM game_rounds newer WHERE newer.session_id=r.session_id AND newer.sequence_no>r.sequence_no) GROUP BY r.session_id ORDER BY min(CASE WHEN r.phase='PREPARING' THEN r.opened_at WHEN r.phase='RESULT' THEN r.result_at ELSE r.deadline END), r.session_id LIMIT 200 OFFSET ?", (rs, row) -> rs.getObject(1, UUID.class), offset);
        offset = sessions.size() == 200 ? offset + 200 : 0;
        long now = System.currentTimeMillis();
        retryAfter.entrySet().removeIf(entry -> entry.getValue() <= now);
        int processed = 0;
        for (UUID session : sessions) {
            if (retryAfter.containsKey(session)) continue;
            if (processed++ >= 50) break;
            try { play.settleTimed(session); }
            catch (RuntimeException failure) { retryAfter.put(session, now + 30000); LOG.warn("Не удалось обработать истёкший игровой раунд", failure); }
        }
    }
}
