-- Each manual command has its own identity and audit record; retries cannot duplicate entries.
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_kind_check;
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_kind_check CHECK (kind IN ('INITIAL', 'QUIZ', 'MARKET', 'MANUAL'));
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_round_check CHECK ((kind = 'INITIAL' AND round_id IS NULL) OR (kind IN ('QUIZ', 'MARKET') AND round_id IS NOT NULL) OR kind = 'MANUAL');
DROP INDEX game_score_round_once;
CREATE UNIQUE INDEX game_score_round_once ON game_score_entries(round_id, player_id, kind) WHERE kind IN ('QUIZ', 'MARKET');
CREATE TABLE game_manual_adjustments (
    id uuid PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES game_sessions(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    author_id bigint NOT NULL REFERENCES users(id),
    amount bigint NOT NULL CHECK (amount <> 0),
    reason varchar(500) NOT NULL CHECK (btrim(reason) <> ''),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX game_manual_adjustments_session_idx ON game_manual_adjustments(session_id, created_at, id);
