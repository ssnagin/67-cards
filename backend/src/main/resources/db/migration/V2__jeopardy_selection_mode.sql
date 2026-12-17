-- Existing published games keep the host-controlled selection behaviour.
ALTER TABLE event_draft_jeopardy_settings ADD COLUMN selection_mode text NOT NULL DEFAULT 'HOST' CHECK (selection_mode IN ('HOST', 'VOTE', 'ROUND_ROBIN'));
ALTER TABLE event_version_jeopardy_settings ADD COLUMN selection_mode text NOT NULL DEFAULT 'HOST' CHECK (selection_mode IN ('HOST', 'VOTE', 'ROUND_ROBIN'));
