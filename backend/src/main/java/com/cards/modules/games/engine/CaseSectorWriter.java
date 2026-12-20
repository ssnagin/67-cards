package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels.CaseSector;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Saves the ordered case-sector snapshot in a single statement. */
final class CaseSectorWriter {
    private CaseSectorWriter() {}

    static void draft(JdbcTemplate db, UUID event, UUID stage, List<CaseSector> sectors) {
        write(db, event, stage, sectors);
    }

    static void published(JdbcTemplate db, UUID stage, List<CaseSector> sectors) {
        write(db, null, stage, sectors);
    }

    private static void write(JdbcTemplate db, UUID event, UUID stage, List<CaseSector> sectors) {
        if (sectors.isEmpty()) return;
        boolean draft = event != null;
        String table = draft ? "event_draft_case_sectors" : "event_version_case_sectors";
        String columns = draft ? "event_id,stage_id,id,position,title,weight,kind,amount,min_percent,max_percent"
            : "stage_id,id,position,title,weight,kind,amount,min_percent,max_percent";
        String row = draft ? "(?,?,?,?,?,?,?,?,?,?)" : "(?,?,?,?,?,?,?,?,?)";
        var args = new ArrayList<Object>();
        for (int i = 0; i < sectors.size(); i++) {
            var sector = sectors.get(i);
            if (draft) args.add(event);
            args.add(stage);
            args.add(draft ? sector.id() : UUID.randomUUID());
            args.add(i);
            args.add(sector.title());
            args.add(sector.weight());
            args.add(sector.kind());
            args.add(sector.amount());
            args.add(sector.minPercent());
            args.add(sector.maxPercent());
        }
        // SQL identifiers above are constants; sector data is always parameterized.
        db.update("INSERT INTO " + table + " (" + columns + ") VALUES "
            + String.join(",", Collections.nCopies(sectors.size(), row)), args.toArray());
    }
}
