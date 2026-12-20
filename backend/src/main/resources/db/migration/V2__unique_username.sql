-- Refuse ambiguous existing accounts rather than silently renaming their logins.
ALTER TABLE users ADD CONSTRAINT users_username_key UNIQUE (username);
