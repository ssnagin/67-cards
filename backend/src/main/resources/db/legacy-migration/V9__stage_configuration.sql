ALTER TABLE event_draft_stages DROP CONSTRAINT event_draft_stages_type_check;
ALTER TABLE event_draft_stages ADD CONSTRAINT event_draft_stages_type_check CHECK (type IN ('QUIZ', 'MARKET'));
ALTER TABLE event_version_stages DROP CONSTRAINT event_version_stages_type_check;
ALTER TABLE event_version_stages ADD CONSTRAINT event_version_stages_type_check CHECK (type IN ('QUIZ', 'MARKET'));

CREATE TABLE event_game_settings (
    event_id uuid PRIMARY KEY REFERENCES events(id) ON DELETE CASCADE,
    initial_balance integer NOT NULL CHECK (initial_balance BETWEEN 0 AND 1000000)
);
INSERT INTO event_game_settings SELECT id, 0 FROM events;
CREATE TABLE event_version_game_settings (
    version_id uuid PRIMARY KEY REFERENCES event_versions(id) ON DELETE CASCADE,
    initial_balance integer NOT NULL CHECK (initial_balance BETWEEN 0 AND 1000000)
);
INSERT INTO event_version_game_settings SELECT id, 0 FROM event_versions;

CREATE TABLE event_draft_quiz_settings (
    event_id uuid NOT NULL, stage_id uuid NOT NULL,
    seconds integer NOT NULL CHECK (seconds BETWEEN 1 AND 3600),
    points integer NOT NULL CHECK (points BETWEEN 0 AND 1000000),
    speed_bonus integer NOT NULL CHECK (speed_bonus BETWEEN 0 AND 1000000),
    wrong_penalty integer NOT NULL CHECK (wrong_penalty BETWEEN 0 AND 1000000),
    PRIMARY KEY (event_id, stage_id),
    FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE
);
INSERT INTO event_draft_quiz_settings SELECT event_id, id, 30, 100, 0, 0 FROM event_draft_stages WHERE type='QUIZ';

CREATE TABLE event_draft_market_settings (
    event_id uuid NOT NULL, stage_id uuid NOT NULL,
    question varchar(500) NOT NULL, outcome_a varchar(200) NOT NULL, outcome_b varchar(200) NOT NULL,
    seconds integer NOT NULL CHECK (seconds BETWEEN 1 AND 3600),
    min_bet integer NOT NULL CHECK (min_bet BETWEEN 0 AND 1000000),
    max_bet integer NOT NULL CHECK (max_bet BETWEEN min_bet AND 1000000),
    allow_change boolean NOT NULL, show_pool boolean NOT NULL,
    no_winners text NOT NULL CHECK (no_winners IN ('NONE', 'RETURN', 'REWARD', 'PENALTY')),
    no_winners_amount integer NOT NULL CHECK (no_winners_amount BETWEEN 0 AND 1000000),
    no_bets text NOT NULL CHECK (no_bets IN ('NONE', 'REWARD', 'PENALTY')),
    no_bets_amount integer NOT NULL CHECK (no_bets_amount BETWEEN 0 AND 1000000),
    PRIMARY KEY (event_id, stage_id),
    FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE
);
CREATE TABLE event_version_quiz_settings (
    stage_id uuid PRIMARY KEY REFERENCES event_version_stages(id) ON DELETE CASCADE,
    speed_bonus integer NOT NULL CHECK (speed_bonus BETWEEN 0 AND 1000000),
    wrong_penalty integer NOT NULL CHECK (wrong_penalty BETWEEN 0 AND 1000000)
);
INSERT INTO event_version_quiz_settings SELECT id, 0, 0 FROM event_version_stages WHERE type='QUIZ';
CREATE TABLE event_version_market_settings (
    stage_id uuid PRIMARY KEY REFERENCES event_version_stages(id) ON DELETE CASCADE,
    question varchar(500) NOT NULL, outcome_a varchar(200) NOT NULL, outcome_b varchar(200) NOT NULL,
    min_bet integer NOT NULL CHECK (min_bet BETWEEN 0 AND 1000000),
    max_bet integer NOT NULL CHECK (max_bet BETWEEN min_bet AND 1000000),
    allow_change boolean NOT NULL, show_pool boolean NOT NULL,
    no_winners text NOT NULL CHECK (no_winners IN ('NONE', 'RETURN', 'REWARD', 'PENALTY')),
    no_winners_amount integer NOT NULL CHECK (no_winners_amount BETWEEN 0 AND 1000000),
    no_bets text NOT NULL CHECK (no_bets IN ('NONE', 'REWARD', 'PENALTY')),
    no_bets_amount integer NOT NULL CHECK (no_bets_amount BETWEEN 0 AND 1000000)
);
