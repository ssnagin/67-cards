ALTER TABLE session_players ADD COLUMN left_at timestamptz;
DROP INDEX session_players_active_seat_idx;
CREATE UNIQUE INDEX session_players_active_seat_idx ON session_players (session_id, seat)
    WHERE kicked_at IS NULL AND left_at IS NULL;
