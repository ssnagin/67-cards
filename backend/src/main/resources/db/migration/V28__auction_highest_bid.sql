-- The owner clarified that the highest accepted bid always wins; the host cannot pick another bid.
-- The old CHECK only allows 'HOST', so it must be dropped before existing rows are updated.
ALTER TABLE event_draft_auction_settings DROP CONSTRAINT event_draft_auction_settings_dispute_method_check;
ALTER TABLE event_version_auction_settings DROP CONSTRAINT event_version_auction_settings_dispute_method_check;

UPDATE event_draft_auction_settings SET dispute_method = 'HIGHEST_BID' WHERE dispute_method = 'HOST';
UPDATE event_version_auction_settings SET dispute_method = 'HIGHEST_BID' WHERE dispute_method = 'HOST';

ALTER TABLE event_draft_auction_settings ALTER COLUMN dispute_method SET DEFAULT 'HIGHEST_BID';
ALTER TABLE event_version_auction_settings ALTER COLUMN dispute_method SET DEFAULT 'HIGHEST_BID';

ALTER TABLE event_draft_auction_settings ADD CONSTRAINT event_draft_auction_settings_dispute_method_check CHECK (dispute_method IN ('HIGHEST_BID'));
ALTER TABLE event_version_auction_settings ADD CONSTRAINT event_version_auction_settings_dispute_method_check CHECK (dispute_method IN ('HIGHEST_BID'));
