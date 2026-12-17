ALTER TABLE event_game_settings ADD COLUMN auto_advance_enabled boolean NOT NULL DEFAULT false;
ALTER TABLE event_game_settings ADD COLUMN auto_advance_delay integer NOT NULL DEFAULT 10 CHECK (auto_advance_delay BETWEEN 3 AND 120);
ALTER TABLE event_version_game_settings ADD COLUMN auto_advance_enabled boolean NOT NULL DEFAULT false;
ALTER TABLE event_version_game_settings ADD COLUMN auto_advance_delay integer NOT NULL DEFAULT 10 CHECK (auto_advance_delay BETWEEN 3 AND 120);
ALTER TABLE game_sessions ADD COLUMN auto_advance_delay integer NOT NULL DEFAULT 10 CHECK (auto_advance_delay BETWEEN 3 AND 120);
UPDATE game_sessions SET auto_advance_delay=auto_advance_seconds WHERE auto_advance_seconds IS NOT NULL;
