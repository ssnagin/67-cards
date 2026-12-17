-- Every state snapshot and command reads balances of one session's players; without this
-- index the score journal is scanned and aggregated as game history grows.
CREATE INDEX game_score_entries_session_player_idx ON game_score_entries (session_id, player_id);
