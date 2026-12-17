ALTER TABLE game_rounds DROP CONSTRAINT game_rounds_phase_check;
ALTER TABLE game_rounds ADD CONSTRAINT game_rounds_phase_check CHECK (phase IN ('BOARD','PREPARING','OPEN','AWAIT_RESULT','RESULT'));
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_kind_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_kind_check CHECK (kind IN ('INITIAL','QUIZ','MARKET','MANUAL','JEOPARDY'));
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_round_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_round_check CHECK ((kind='INITIAL' AND round_id IS NULL) OR (kind IN ('QUIZ','MARKET','JEOPARDY') AND round_id IS NOT NULL) OR kind='MANUAL');
CREATE UNIQUE INDEX game_score_jeopardy_once ON game_score_entries(round_id, player_id) WHERE kind='JEOPARDY';
