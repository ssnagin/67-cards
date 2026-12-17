ALTER TABLE event_draft_market_settings ADD COLUMN image_id uuid;
ALTER TABLE event_version_market_settings ADD COLUMN image_id uuid;
ALTER TABLE event_version_questions ADD COLUMN image_id uuid;
ALTER TABLE event_version_questions ADD COLUMN source_deck_id varchar(24);
