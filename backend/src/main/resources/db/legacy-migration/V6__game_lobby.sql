CREATE TABLE game_sessions (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL,
    event_version_id uuid NOT NULL,
    event_revision bigint NOT NULL,
    join_code varchar(6) NOT NULL UNIQUE CHECK (join_code ~ '^[0-9]{6}$'),
    invite_id uuid NOT NULL UNIQUE,
    status text NOT NULL CHECK (status IN ('LOBBY', 'EXPIRED')),
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL CHECK (expires_at > created_at),
    FOREIGN KEY (event_id, event_version_id, event_revision)
        REFERENCES event_versions (event_id, id, revision) ON DELETE CASCADE
);

CREATE INDEX game_sessions_event_version_idx ON game_sessions (event_id, event_version_id);
CREATE UNIQUE INDEX game_sessions_open_version_idx ON game_sessions (event_version_id) WHERE status = 'LOBBY';

CREATE TABLE session_players (
    id uuid PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES game_sessions (id) ON DELETE CASCADE,
    name varchar(80) NOT NULL CHECK (btrim(name) <> ''),
    seat smallint NOT NULL CHECK (seat BETWEEN 1 AND 30),
    token_hash bytea NOT NULL CHECK (octet_length(token_hash) = 32),
    join_request_id uuid NOT NULL,
    UNIQUE (session_id, seat),
    UNIQUE (session_id, token_hash),
    UNIQUE (session_id, join_request_id)
);
