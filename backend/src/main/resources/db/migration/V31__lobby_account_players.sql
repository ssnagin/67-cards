-- A signed-in account has at most one identity within a session.
ALTER TABLE session_players ADD COLUMN user_id bigint REFERENCES users(id) ON DELETE SET NULL;
CREATE UNIQUE INDEX session_players_session_user_idx ON session_players(session_id, user_id) WHERE user_id IS NOT NULL;
