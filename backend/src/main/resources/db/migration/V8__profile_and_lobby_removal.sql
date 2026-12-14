ALTER TABLE users ADD COLUMN description varchar(2000) NOT NULL DEFAULT '';

-- Keep the join receipt and token hash to reject retries after removal.
ALTER TABLE session_players ADD COLUMN kicked_at timestamptz;
ALTER TABLE session_players DROP CONSTRAINT session_players_session_id_seat_key;
CREATE UNIQUE INDEX session_players_active_seat_idx ON session_players (session_id, seat) WHERE kicked_at IS NULL;

-- A fresh snapshot may share the draft revision while its source cards have changed.
ALTER TABLE event_versions DROP CONSTRAINT event_versions_event_id_revision_key;
