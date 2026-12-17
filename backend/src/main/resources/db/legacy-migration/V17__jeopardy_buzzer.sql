-- Store each accepted press once. The session row lock serializes positions across concurrent requests.
ALTER TABLE event_draft_stages DROP CONSTRAINT event_draft_stages_type_check;
ALTER TABLE event_draft_stages ADD CONSTRAINT event_draft_stages_type_check CHECK (type IN ('QUIZ', 'MARKET', 'JEOPARDY'));
ALTER TABLE event_version_stages DROP CONSTRAINT event_version_stages_type_check;
ALTER TABLE event_version_stages ADD CONSTRAINT event_version_stages_type_check CHECK (type IN ('QUIZ', 'MARKET', 'JEOPARDY'));
CREATE TABLE game_jeopardy_presses (
    round_id uuid NOT NULL REFERENCES game_rounds(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    position smallint NOT NULL CHECK (position BETWEEN 1 AND 30),
    received_at timestamptz NOT NULL,
    PRIMARY KEY (round_id, player_id),
    UNIQUE (round_id, position)
);
