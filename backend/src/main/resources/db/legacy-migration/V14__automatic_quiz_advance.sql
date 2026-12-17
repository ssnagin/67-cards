ALTER TABLE game_sessions ADD COLUMN auto_advance_seconds integer CHECK (auto_advance_seconds BETWEEN 3 AND 120);
ALTER TABLE game_rounds ADD COLUMN result_at timestamptz;
UPDATE game_rounds SET result_at=clock_timestamp() WHERE phase='RESULT';
