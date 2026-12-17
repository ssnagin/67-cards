ALTER TABLE event_draft_stages DROP CONSTRAINT event_draft_stages_type_check;
ALTER TABLE event_draft_stages ADD CONSTRAINT event_draft_stages_type_check CHECK (type IN ('QUIZ', 'MARKET', 'JEOPARDY', 'AUCTION'));
ALTER TABLE event_version_stages DROP CONSTRAINT event_version_stages_type_check;
ALTER TABLE event_version_stages ADD CONSTRAINT event_version_stages_type_check CHECK (type IN ('QUIZ', 'MARKET', 'JEOPARDY', 'AUCTION'));

CREATE TABLE event_draft_auction_settings (
    event_id uuid NOT NULL, stage_id uuid NOT NULL,
    seconds integer NOT NULL CHECK (seconds BETWEEN 1 AND 3600),
    minimum_step integer NOT NULL CHECK (minimum_step BETWEEN 1 AND 1000000),
    extension_seconds integer NOT NULL CHECK (extension_seconds BETWEEN 0 AND 3600),
    PRIMARY KEY (event_id, stage_id),
    FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE
);
CREATE TABLE event_draft_auction_lots (
    event_id uuid NOT NULL, stage_id uuid NOT NULL, id uuid NOT NULL,
    position integer NOT NULL CHECK (position >= 0), title varchar(200) NOT NULL,
    description text NOT NULL, reward text NOT NULL, start_price bigint NOT NULL CHECK (start_price >= 0),
    PRIMARY KEY (event_id, stage_id, id), UNIQUE (event_id, stage_id, position),
    FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_auction_settings(event_id, stage_id) ON DELETE CASCADE
);
CREATE TABLE event_version_auction_settings (
    stage_id uuid PRIMARY KEY REFERENCES event_version_stages(id) ON DELETE CASCADE,
    minimum_step integer NOT NULL CHECK (minimum_step > 0),
    extension_seconds integer NOT NULL CHECK (extension_seconds >= 0)
);
CREATE TABLE event_version_auction_lots (
    id uuid PRIMARY KEY, stage_id uuid NOT NULL REFERENCES event_version_stages(id) ON DELETE CASCADE,
    position integer NOT NULL CHECK (position >= 0), title varchar(200) NOT NULL,
    description text NOT NULL, reward text NOT NULL, start_price bigint NOT NULL CHECK (start_price >= 0),
    UNIQUE (stage_id, position), UNIQUE (stage_id, id)
);
CREATE TABLE game_auction_rounds (
    round_id uuid PRIMARY KEY REFERENCES game_rounds(id) ON DELETE CASCADE,
    stage_id uuid NOT NULL, lot_id uuid NOT NULL,
    winner_id uuid REFERENCES session_players(id), winning_bid bigint,
    FOREIGN KEY (stage_id, lot_id) REFERENCES event_version_auction_lots(stage_id, id),
    CHECK ((winner_id IS NULL) = (winning_bid IS NULL))
);
CREATE TABLE game_auction_bids (
    id uuid PRIMARY KEY, round_id uuid NOT NULL REFERENCES game_auction_rounds(round_id) ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES session_players(id), amount bigint NOT NULL CHECK (amount >= 0),
    accepted_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX game_auction_bids_round_idx ON game_auction_bids(round_id, amount DESC);
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_kind_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_kind_check CHECK (kind IN ('INITIAL','QUIZ','MARKET','MANUAL','JEOPARDY','LEADER_DRAW','AUCTION'));
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_round_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_round_check CHECK ((kind='INITIAL' AND round_id IS NULL) OR (kind IN ('QUIZ','MARKET','JEOPARDY','LEADER_DRAW','AUCTION') AND round_id IS NOT NULL) OR kind='MANUAL');
