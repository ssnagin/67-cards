-- A null penalty preserves the rule that an incorrect answer costs the question's value.
CREATE TABLE event_draft_jeopardy_settings (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    seconds integer NOT NULL CHECK (seconds BETWEEN 1 AND 3600),
    wrong_penalty integer CHECK (wrong_penalty BETWEEN 0 AND 1000000),
    PRIMARY KEY (event_id, stage_id),
    FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE
);
INSERT INTO event_draft_jeopardy_settings(event_id, stage_id, seconds, wrong_penalty)
SELECT event_id, id, 30, NULL FROM event_draft_stages WHERE type='JEOPARDY';
CREATE TABLE event_version_jeopardy_settings (
    stage_id uuid PRIMARY KEY REFERENCES event_version_stages(id) ON DELETE CASCADE,
    wrong_penalty integer CHECK (wrong_penalty BETWEEN 0 AND 1000000)
);
INSERT INTO event_version_jeopardy_settings(stage_id, wrong_penalty)
SELECT id, NULL FROM event_version_stages WHERE type='JEOPARDY';
