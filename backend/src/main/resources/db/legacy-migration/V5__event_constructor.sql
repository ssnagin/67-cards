-- Draft stages keep references to Mongo collections. A published version owns a copy of the playable content.
CREATE TABLE events (
    id uuid PRIMARY KEY,
    owner_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title varchar(200) NOT NULL,
    revision bigint NOT NULL CHECK (revision > 0),
    updated_at timestamptz NOT NULL,
    published_version_id uuid,
    published_revision bigint,
    CHECK ((published_version_id IS NULL) = (published_revision IS NULL)),
    CHECK (published_revision <= revision)
);

CREATE INDEX events_owner_updated_idx ON events (owner_id, updated_at DESC, id);

CREATE TABLE event_draft_stages (
    event_id uuid NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    id uuid NOT NULL,
    position integer NOT NULL CHECK (position >= 0),
    type text NOT NULL CHECK (type = 'QUIZ'),
    title varchar(200) NOT NULL,
    deck_id text,
    PRIMARY KEY (event_id, id),
    UNIQUE (event_id, position)
);

CREATE TABLE event_versions (
    id uuid PRIMARY KEY,
    event_id uuid NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    revision bigint NOT NULL CHECK (revision > 0),
    title varchar(200) NOT NULL,
    created_at timestamptz NOT NULL,
    UNIQUE (event_id, revision),
    UNIQUE (event_id, id, revision)
);

ALTER TABLE events ADD CONSTRAINT event_published_version_fk
    FOREIGN KEY (id, published_version_id, published_revision)
    REFERENCES event_versions (event_id, id, revision) DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE event_version_stages (
    id uuid PRIMARY KEY,
    version_id uuid NOT NULL REFERENCES event_versions(id) ON DELETE CASCADE,
    position integer NOT NULL CHECK (position >= 0),
    title varchar(200) NOT NULL,
    type text NOT NULL CHECK (type = 'QUIZ'),
    seconds integer NOT NULL DEFAULT 30 CHECK (seconds > 0),
    points integer NOT NULL DEFAULT 100 CHECK (points >= 0),
    UNIQUE (version_id, position)
);

CREATE TABLE event_version_questions (
    id uuid PRIMARY KEY,
    stage_id uuid NOT NULL REFERENCES event_version_stages(id) ON DELETE CASCADE,
    position integer NOT NULL CHECK (position >= 0),
    question jsonb NOT NULL,
    answer jsonb NOT NULL,
    UNIQUE (stage_id, position)
);

CREATE TABLE event_version_options (
    question_id uuid NOT NULL REFERENCES event_version_questions(id) ON DELETE CASCADE,
    position integer NOT NULL CHECK (position >= 0),
    text text NOT NULL,
    correct boolean NOT NULL,
    PRIMARY KEY (question_id, position)
);

CREATE UNIQUE INDEX event_version_one_correct_option_idx ON event_version_options (question_id) WHERE correct;
