ALTER TABLE game_sessions DROP CONSTRAINT game_sessions_status_check;
ALTER TABLE game_sessions ADD CONSTRAINT game_sessions_status_check CHECK (status IN ('LOBBY', 'EXPIRED', 'CLOSED'));
