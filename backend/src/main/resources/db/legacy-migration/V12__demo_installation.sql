CREATE TABLE demo_installation (
    name varchar(32) PRIMARY KEY,
    user_id bigint NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    deck_id varchar(24),
    event_id uuid NOT NULL UNIQUE,
    completed boolean NOT NULL DEFAULT false
);
