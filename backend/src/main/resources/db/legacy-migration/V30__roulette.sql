ALTER TABLE event_draft_stages DROP CONSTRAINT event_draft_stages_type_check;
ALTER TABLE event_draft_stages ADD CONSTRAINT event_draft_stages_type_check CHECK (type IN ('QUIZ','MARKET','JEOPARDY','AUCTION','ROULETTE'));
ALTER TABLE event_version_stages DROP CONSTRAINT event_version_stages_type_check;
ALTER TABLE event_version_stages ADD CONSTRAINT event_version_stages_type_check CHECK (type IN ('QUIZ','MARKET','JEOPARDY','AUCTION','ROULETTE'));
CREATE TABLE event_draft_roulette_settings (
 event_id uuid NOT NULL, stage_id uuid NOT NULL, seconds integer NOT NULL CHECK(seconds BETWEEN 1 AND 3600),
 min_bet bigint NOT NULL CHECK(min_bet BETWEEN 1 AND 1000000), max_bet bigint NOT NULL CHECK(max_bet BETWEEN min_bet AND 1000000),
 PRIMARY KEY(event_id,stage_id), FOREIGN KEY(event_id,stage_id) REFERENCES event_draft_stages(event_id,id) ON DELETE CASCADE
);
CREATE TABLE event_draft_roulette_sectors (
 event_id uuid NOT NULL, stage_id uuid NOT NULL, number integer NOT NULL CHECK(number BETWEEN 0 AND 36), weight integer NOT NULL CHECK(weight BETWEEN 0 AND 1000000),
 PRIMARY KEY(event_id,stage_id,number), FOREIGN KEY(event_id,stage_id) REFERENCES event_draft_roulette_settings(event_id,stage_id) ON DELETE CASCADE
);
CREATE TABLE event_draft_roulette_multipliers (
 event_id uuid NOT NULL, stage_id uuid NOT NULL, kind text NOT NULL CHECK(kind IN ('NUMBER','RED','BLACK','EVEN','ODD')), multiplier numeric(8,2) NOT NULL CHECK(multiplier BETWEEN 0 AND 1000),
 PRIMARY KEY(event_id,stage_id,kind), FOREIGN KEY(event_id,stage_id) REFERENCES event_draft_roulette_settings(event_id,stage_id) ON DELETE CASCADE
);
CREATE TABLE event_version_roulette_settings (stage_id uuid PRIMARY KEY REFERENCES event_version_stages(id) ON DELETE CASCADE, min_bet bigint NOT NULL CHECK(min_bet BETWEEN 1 AND 1000000), max_bet bigint NOT NULL CHECK(max_bet BETWEEN min_bet AND 1000000));
CREATE TABLE event_version_roulette_sectors (stage_id uuid NOT NULL REFERENCES event_version_roulette_settings(stage_id) ON DELETE CASCADE, number integer NOT NULL CHECK(number BETWEEN 0 AND 36), weight integer NOT NULL CHECK(weight BETWEEN 0 AND 1000000), PRIMARY KEY(stage_id,number));
CREATE TABLE event_version_roulette_multipliers (stage_id uuid NOT NULL REFERENCES event_version_roulette_settings(stage_id) ON DELETE CASCADE, kind text NOT NULL CHECK(kind IN ('NUMBER','RED','BLACK','EVEN','ODD')), multiplier numeric(8,2) NOT NULL CHECK(multiplier BETWEEN 0 AND 1000), PRIMARY KEY(stage_id,kind));
CREATE TABLE game_roulette_bets (id uuid PRIMARY KEY, round_id uuid NOT NULL REFERENCES game_rounds(id) ON DELETE CASCADE, player_id uuid NOT NULL REFERENCES session_players(id), kind text NOT NULL, number integer, amount bigint NOT NULL CHECK(amount > 0), CHECK ((kind='NUMBER' AND number IS NOT NULL AND number BETWEEN 0 AND 36) OR (kind IN ('RED','BLACK','EVEN','ODD') AND number IS NULL)));
CREATE INDEX game_roulette_bets_round_player ON game_roulette_bets(round_id,player_id);
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_kind_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_kind_check CHECK (kind IN ('INITIAL','QUIZ','MARKET','MANUAL','JEOPARDY','LEADER_DRAW','AUCTION','ROULETTE'));
ALTER TABLE game_score_entries DROP CONSTRAINT game_score_entries_round_check;
ALTER TABLE game_score_entries ADD CONSTRAINT game_score_entries_round_check CHECK ((kind='INITIAL' AND round_id IS NULL) OR (kind IN ('QUIZ','MARKET','JEOPARDY','LEADER_DRAW','AUCTION','ROULETTE') AND round_id IS NOT NULL) OR kind='MANUAL');
CREATE UNIQUE INDEX game_score_roulette_once ON game_score_entries(round_id,player_id) WHERE kind='ROULETTE';
ALTER TABLE game_rounds DROP CONSTRAINT game_rounds_result_check;
ALTER TABLE game_rounds ADD CONSTRAINT game_rounds_result_check CHECK (result BETWEEN 0 AND 36);
