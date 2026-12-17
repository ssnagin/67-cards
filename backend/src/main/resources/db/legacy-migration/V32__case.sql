-- Stage type CASE: every active player gets an independent server-side weighted roll
-- and an individual effect applied to their balance.
ALTER TABLE event_draft_stages DROP CONSTRAINT event_draft_stages_type_check;
ALTER TABLE event_draft_stages ADD CONSTRAINT event_draft_stages_type_check CHECK (type IN ('QUIZ','MARKET','JEOPARDY','AUCTION','ROULETTE','CASE'));
ALTER TABLE event_version_stages DROP CONSTRAINT event_version_stages_type_check;
ALTER TABLE event_version_stages ADD CONSTRAINT event_version_stages_type_check CHECK (type IN ('QUIZ','MARKET','JEOPARDY','AUCTION','ROULETTE','CASE'));

-- launch_mode: AUTO reveals the stored result after the shared countdown, HOST waits for the host's command.
CREATE TABLE event_draft_case_settings (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    launch_mode text NOT NULL CHECK (launch_mode IN ('AUTO','HOST')),
    PRIMARY KEY (event_id, stage_id),
    FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE
);
-- kind POINTS: fixed signed amount. kind PERCENT: signed percent drawn in [min_percent, max_percent] of the player's balance.
CREATE TABLE event_draft_case_sectors (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    id uuid NOT NULL,
    position integer NOT NULL CHECK (position >= 0),
    title text NOT NULL CHECK (length(btrim(title)) BETWEEN 1 AND 200),
    weight integer NOT NULL CHECK (weight BETWEEN 0 AND 1000000),
    kind text NOT NULL CHECK (kind IN ('POINTS','PERCENT')),
    amount bigint,
    min_percent integer,
    max_percent integer,
    CHECK ((kind = 'POINTS' AND amount BETWEEN -1000000000 AND 1000000000 AND min_percent IS NULL AND max_percent IS NULL)
        OR (kind = 'PERCENT' AND amount IS NULL AND min_percent BETWEEN -100 AND 1000 AND max_percent BETWEEN min_percent AND 1000)),
    PRIMARY KEY (event_id, stage_id, id),
    FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_case_settings(event_id, stage_id) ON DELETE CASCADE
);
CREATE TABLE event_version_case_settings (
    stage_id uuid PRIMARY KEY REFERENCES event_version_stages(id) ON DELETE CASCADE,
    launch_mode text NOT NULL CHECK (launch_mode IN ('AUTO','HOST'))
);
CREATE TABLE event_version_case_sectors (
    id uuid PRIMARY KEY,
    stage_id uuid NOT NULL REFERENCES event_version_case_settings(stage_id) ON DELETE CASCADE,
    position integer NOT NULL CHECK (position >= 0),
    title text NOT NULL CHECK (length(btrim(title)) BETWEEN 1 AND 200),
    weight integer NOT NULL CHECK (weight BETWEEN 0 AND 1000000),
    kind text NOT NULL CHECK (kind IN ('POINTS','PERCENT')),
    amount bigint,
    min_percent integer,
    max_percent integer,
    CHECK ((kind = 'POINTS' AND amount BETWEEN -1000000000 AND 1000000000 AND min_percent IS NULL AND max_percent IS NULL)
        OR (kind = 'PERCENT' AND amount IS NULL AND min_percent BETWEEN -100 AND 1000 AND max_percent BETWEEN min_percent AND 1000)),
    UNIQUE (stage_id, position)
);

-- The drawn sector, the chosen percent and both amounts are stored with the round to make replay deterministic.
CREATE TABLE game_case_results (
    round_id uuid NOT NULL REFERENCES game_rounds(id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id),
    sector_id uuid NOT NULL REFERENCES event_version_case_sectors(id),
    percent integer,
    base_amount bigint NOT NULL,
    amount bigint NOT NULL,
    PRIMARY KEY (round_id, player_id)
);

ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_kind_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_kind_check CHECK (kind IN ('INITIAL','QUIZ','MARKET','MANUAL','JEOPARDY','LEADER_DRAW','AUCTION','ROULETTE','CASE'));
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_round_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_round_check CHECK ((kind='INITIAL' AND round_id IS NULL) OR (kind IN ('QUIZ','MARKET','JEOPARDY','LEADER_DRAW','AUCTION','ROULETTE','CASE') AND round_id IS NOT NULL) OR kind='MANUAL');
