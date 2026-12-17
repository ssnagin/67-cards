-- Settings and per-rank percentages belong to the event, and are copied into each published version.
CREATE TABLE event_dynamic_balance (
    event_id uuid PRIMARY KEY REFERENCES events(id) ON DELETE CASCADE,
    enabled boolean NOT NULL DEFAULT false,
    reduction_enabled boolean NOT NULL DEFAULT false,
    lead_threshold_percent bigint CHECK (lead_threshold_percent BETWEEN 0 AND 1000000000),
    reduction_faces integer NOT NULL DEFAULT 1 CHECK (reduction_faces BETWEEN 1 AND 6),
    CHECK (NOT reduction_enabled OR lead_threshold_percent IS NOT NULL)
);
CREATE TABLE event_rank_modifiers (
    event_id uuid NOT NULL REFERENCES event_dynamic_balance(event_id) ON DELETE CASCADE,
    position smallint NOT NULL CHECK (position BETWEEN 1 AND 3),
    leader_penalty integer NOT NULL CHECK (leader_penalty BETWEEN 0 AND 100),
    trailing_bonus integer NOT NULL CHECK (trailing_bonus BETWEEN 0 AND 100),
    PRIMARY KEY (event_id, position)
);
CREATE TABLE event_version_dynamic_balance (
    version_id uuid PRIMARY KEY REFERENCES event_versions(id) ON DELETE CASCADE,
    enabled boolean NOT NULL DEFAULT false,
    reduction_enabled boolean NOT NULL DEFAULT false,
    lead_threshold_percent bigint CHECK (lead_threshold_percent BETWEEN 0 AND 1000000000),
    reduction_faces integer NOT NULL DEFAULT 1 CHECK (reduction_faces BETWEEN 1 AND 6),
    CHECK (NOT reduction_enabled OR lead_threshold_percent IS NOT NULL)
);
CREATE TABLE event_version_rank_modifiers (
    version_id uuid NOT NULL REFERENCES event_version_dynamic_balance(version_id) ON DELETE CASCADE,
    position smallint NOT NULL CHECK (position BETWEEN 1 AND 3),
    leader_penalty integer NOT NULL CHECK (leader_penalty BETWEEN 0 AND 100),
    trailing_bonus integer NOT NULL CHECK (trailing_bonus BETWEEN 0 AND 100),
    PRIMARY KEY (version_id, position)
);
INSERT INTO event_dynamic_balance(event_id) SELECT id FROM events;
INSERT INTO event_rank_modifiers(event_id, position, leader_penalty, trailing_bonus)
SELECT event_id, p, (ARRAY[15,10,5])[p], (ARRAY[50,25,15])[p] FROM event_dynamic_balance CROSS JOIN generate_series(1,3) p;
INSERT INTO event_version_dynamic_balance(version_id) SELECT id FROM event_versions;
INSERT INTO event_version_rank_modifiers(version_id, position, leader_penalty, trailing_bonus)
SELECT version_id, p, (ARRAY[15,10,5])[p], (ARRAY[50,25,15])[p] FROM event_version_dynamic_balance CROSS JOIN generate_series(1,3) p;
