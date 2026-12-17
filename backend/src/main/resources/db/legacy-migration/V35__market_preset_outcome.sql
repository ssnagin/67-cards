ALTER TABLE event_draft_market_settings ADD COLUMN preset_outcome smallint CHECK (preset_outcome IN (0, 1));
ALTER TABLE event_version_market_settings ADD COLUMN preset_outcome smallint CHECK (preset_outcome IN (0, 1));
