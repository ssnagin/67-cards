-- Draft categories refer to card collections; publication owns immutable category and question snapshots.
CREATE TABLE event_draft_jeopardy_categories (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    id uuid NOT NULL,
    position integer NOT NULL CHECK (position >= 0),
    title varchar(200) NOT NULL CHECK (btrim(title) <> ''),
    deck_id text NOT NULL CHECK (btrim(deck_id) <> ''),
    PRIMARY KEY (event_id, stage_id, id),
    UNIQUE (event_id, stage_id, position),
    FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE
);
CREATE TABLE event_draft_jeopardy_prices (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    category_id uuid NOT NULL,
    source_card_id text NOT NULL CHECK (btrim(source_card_id) <> ''),
    points integer NOT NULL CHECK (points BETWEEN 1 AND 1000000),
    PRIMARY KEY (event_id, stage_id, category_id, source_card_id),
    FOREIGN KEY (event_id, stage_id, category_id) REFERENCES event_draft_jeopardy_categories(event_id, stage_id, id) ON DELETE CASCADE
);
CREATE TABLE event_version_jeopardy_categories (
    id uuid PRIMARY KEY,
    stage_id uuid NOT NULL REFERENCES event_version_stages(id) ON DELETE CASCADE,
    position integer NOT NULL CHECK (position >= 0),
    title varchar(200) NOT NULL CHECK (btrim(title) <> ''),
    UNIQUE (stage_id, id),
    UNIQUE (stage_id, position)
);
ALTER TABLE event_version_questions ADD CONSTRAINT event_version_questions_stage_id_id_key UNIQUE (stage_id, id);
CREATE TABLE event_version_jeopardy_questions (
    stage_id uuid NOT NULL,
    category_id uuid NOT NULL,
    question_id uuid NOT NULL,
    points integer NOT NULL CHECK (points BETWEEN 1 AND 1000000),
    PRIMARY KEY (question_id),
    FOREIGN KEY (stage_id, category_id) REFERENCES event_version_jeopardy_categories(stage_id, id) ON DELETE CASCADE,
    FOREIGN KEY (stage_id, question_id) REFERENCES event_version_questions(stage_id, id) ON DELETE CASCADE
);
