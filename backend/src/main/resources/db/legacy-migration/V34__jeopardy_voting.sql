ALTER TABLE event_draft_jeopardy_settings ADD COLUMN vote_close_mode text NOT NULL DEFAULT 'ALL' CHECK (vote_close_mode IN ('ALL', 'HOST'));
ALTER TABLE event_version_jeopardy_settings ADD COLUMN vote_close_mode text NOT NULL DEFAULT 'ALL' CHECK (vote_close_mode IN ('ALL', 'HOST'));
CREATE TABLE game_jeopardy_votes (
    round_id uuid NOT NULL REFERENCES game_rounds(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    question_id uuid NOT NULL REFERENCES event_version_questions(id),
    PRIMARY KEY (round_id, player_id)
);
CREATE TABLE game_jeopardy_selectors (
    round_id uuid PRIMARY KEY REFERENCES game_rounds(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id)
);
