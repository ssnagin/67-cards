ALTER TABLE game_sessions DROP CONSTRAINT game_sessions_status_check;
ALTER TABLE game_sessions ADD CONSTRAINT game_sessions_status_check CHECK (status IN ('LOBBY', 'EXPIRED', 'CLOSED', 'RUNNING', 'FINISHED'));

-- Every command affecting a room is serialized using its game_sessions row.
CREATE TABLE game_rounds (
    id uuid PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES game_sessions(id) ON DELETE CASCADE,
    stage_id uuid NOT NULL REFERENCES event_version_stages(id),
    question_id uuid REFERENCES event_version_questions(id),
    sequence_no integer NOT NULL CHECK (sequence_no >= 0),
    phase text NOT NULL CHECK (phase IN ('PREPARING', 'OPEN', 'AWAIT_RESULT', 'RESULT')),
    opened_at timestamptz NOT NULL,
    deadline timestamptz NOT NULL,
    result integer CHECK (result IN (0,1)),
    UNIQUE (session_id, sequence_no)
);
CREATE TABLE game_quiz_answers (
    round_id uuid NOT NULL REFERENCES game_rounds(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    option_position integer NOT NULL,
    received_at timestamptz NOT NULL,
    PRIMARY KEY (round_id, player_id)
);
CREATE TABLE game_market_bets (
    round_id uuid NOT NULL REFERENCES game_rounds(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    outcome smallint NOT NULL CHECK (outcome IN (0,1)),
    amount bigint NOT NULL CHECK (amount >= 0),
    revision bigint NOT NULL CHECK (revision > 0),
    PRIMARY KEY (round_id, player_id, outcome)
);
-- Entries, rather than a mutable balance, remain the authority for all calculations.
CREATE TABLE game_score_entries (
    session_id uuid NOT NULL REFERENCES game_sessions(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    round_id uuid REFERENCES game_rounds(id) ON DELETE CASCADE,
    kind text NOT NULL CHECK (kind IN ('INITIAL', 'QUIZ', 'MARKET')),
    amount bigint NOT NULL,
    CHECK ((kind='INITIAL') = (round_id IS NULL))
);
CREATE UNIQUE INDEX game_score_initial_once ON game_score_entries(session_id, player_id) WHERE kind='INITIAL';
CREATE UNIQUE INDEX game_score_round_once ON game_score_entries(round_id, player_id, kind) WHERE round_id IS NOT NULL;
CREATE INDEX game_rounds_open_deadline ON game_rounds(deadline, session_id) WHERE phase='OPEN';
CREATE INDEX game_rounds_preparing_opened ON game_rounds(opened_at, session_id) WHERE phase='PREPARING';
