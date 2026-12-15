ALTER TABLE event_draft_jeopardy_settings ADD COLUMN answer_mode text NOT NULL DEFAULT 'MANUAL' CHECK (answer_mode IN ('MANUAL', 'CHOICE'));
ALTER TABLE event_draft_jeopardy_settings ADD COLUMN manual_bonus_percent integer NOT NULL DEFAULT 100 CHECK (manual_bonus_percent BETWEEN 100 AND 1000);
ALTER TABLE event_version_jeopardy_settings ADD COLUMN answer_mode text NOT NULL DEFAULT 'MANUAL' CHECK (answer_mode IN ('MANUAL', 'CHOICE'));
ALTER TABLE event_version_jeopardy_settings ADD COLUMN manual_bonus_percent integer NOT NULL DEFAULT 100 CHECK (manual_bonus_percent BETWEEN 100 AND 1000);
CREATE TABLE game_jeopardy_answers (
    round_id uuid NOT NULL REFERENCES game_rounds(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    option_position integer,
    correct boolean NOT NULL,
    PRIMARY KEY (round_id, player_id)
);
