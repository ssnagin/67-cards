package com.cards.modules.games.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Writes numbered roulette weights as one statement for drafts and versions. */
final class RouletteSectorWriter {
    private static final String WEIGHTS = String.join(",", Collections.nCopies(37, "?"));

    private RouletteSectorWriter() {}

    static void draft(JdbcTemplate db, UUID event, UUID stage, List<Integer> weights) {
        write(db, "event_draft_roulette_sectors", "event_id, stage_id, number, weight", "?, ?,", List.of(event, stage), weights);
    }

    static void published(JdbcTemplate db, UUID stage, List<Integer> weights) {
        write(db, "event_version_roulette_sectors", "stage_id, number, weight", "?,", List.of(stage), weights);
    }

    private static void write(JdbcTemplate db, String table, String columns, String ids, List<UUID> keys, List<Integer> weights) {
        var args = new ArrayList<Object>(keys);
        args.addAll(weights);
        // Table and column names are fixed above; only data is passed as parameters.
        db.update("""
            INSERT INTO %s (%s)
            SELECT %s sector.ordinality::integer - 1, sector.weight
            FROM unnest(ARRAY[%s]::integer[]) WITH ORDINALITY AS sector(weight, ordinality)
            """.formatted(table, columns, ids, WEIGHTS), args.toArray());
    }
}
