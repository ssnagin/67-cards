-- Auction rules agreed with the owner: host closes manually without a timer or a timed lot
-- extended only when a bid arrives in the last extension window, free bidding with linear or
-- exponential minimum step, host decides disputed winners, and an empty lot is skipped.
ALTER TABLE event_draft_auction_settings
    ADD COLUMN close_mode text NOT NULL DEFAULT 'TIMED' CHECK (close_mode IN ('TIMED', 'HOST')),
    ADD COLUMN step_type text NOT NULL DEFAULT 'LINEAR' CHECK (step_type IN ('LINEAR', 'EXPONENTIAL')),
    ADD COLUMN dispute_method text NOT NULL DEFAULT 'HOST' CHECK (dispute_method IN ('HOST')),
    ADD COLUMN no_bid_action text NOT NULL DEFAULT 'SKIP' CHECK (no_bid_action IN ('SKIP'));

ALTER TABLE event_version_auction_settings
    ADD COLUMN close_mode text NOT NULL DEFAULT 'TIMED' CHECK (close_mode IN ('TIMED', 'HOST')),
    ADD COLUMN step_type text NOT NULL DEFAULT 'LINEAR' CHECK (step_type IN ('LINEAR', 'EXPONENTIAL')),
    ADD COLUMN dispute_method text NOT NULL DEFAULT 'HOST' CHECK (dispute_method IN ('HOST')),
    ADD COLUMN no_bid_action text NOT NULL DEFAULT 'SKIP' CHECK (no_bid_action IN ('SKIP'));

ALTER TABLE event_draft_auction_lots ADD COLUMN image_id uuid;
ALTER TABLE event_version_auction_lots ADD COLUMN image_id uuid;

-- Host-closed auctions have no deadline at all.
ALTER TABLE game_rounds ALTER COLUMN deadline DROP NOT NULL;

-- One round per lot of a stage, even if a command is retried concurrently.
ALTER TABLE game_auction_rounds ADD CONSTRAINT game_auction_rounds_lot_unique UNIQUE (stage_id, lot_id);
