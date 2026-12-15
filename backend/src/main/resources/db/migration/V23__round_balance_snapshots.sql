-- Rank snapshots and draws are immutable per round; both are written with the score ledger.
CREATE TABLE game_round_rank_snapshot (
    round_id uuid NOT NULL REFERENCES game_rounds(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    leader_rank integer NOT NULL CHECK (leader_rank > 0),
    trailing_rank integer NOT NULL CHECK (trailing_rank > 0),
    PRIMARY KEY (round_id, player_id)
);
CREATE TABLE game_leader_draws (
    round_id uuid PRIMARY KEY REFERENCES game_rounds(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    face integer NOT NULL CHECK (face BETWEEN 1 AND 6),
    applied boolean NOT NULL,
    balance_before bigint NOT NULL,
    balance_after bigint NOT NULL
);
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_kind_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_kind_check CHECK (kind IN ('INITIAL','QUIZ','MARKET','MANUAL','JEOPARDY','LEADER_DRAW'));
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_round_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_round_check CHECK ((kind='INITIAL' AND round_id IS NULL) OR (kind IN ('QUIZ','MARKET','JEOPARDY','LEADER_DRAW') AND round_id IS NOT NULL) OR kind='MANUAL');
CREATE UNIQUE INDEX game_score_leader_draw_once ON game_score_entries(round_id) WHERE kind='LEADER_DRAW';
