CREATE TABLE market_video_assets (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    duration_ms integer NOT NULL CHECK (duration_ms BETWEEN 1 AND 300000),
    size_bytes bigint NOT NULL CHECK (size_bytes BETWEEN 1 AND 52428800),
    UNIQUE (event_id, id)
);
ALTER TABLE event_draft_market_settings ADD COLUMN video_id uuid;
ALTER TABLE event_draft_market_settings ADD FOREIGN KEY (event_id, video_id) REFERENCES market_video_assets(event_id, id);
ALTER TABLE event_version_market_settings ADD COLUMN video_id uuid REFERENCES market_video_assets(id);
CREATE TABLE game_market_reveals (
    round_id uuid PRIMARY KEY REFERENCES game_rounds(id) ON DELETE CASCADE,
    started_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
