package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels.AuctionLot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Saves a draft or immutable auction lot snapshot in one statement. */
final class AuctionLotWriter {
    private AuctionLotWriter() {}

    static void draft(JdbcTemplate db, UUID event, UUID stage, List<AuctionLot> lots) {
        write(db, event, stage, lots);
    }

    static void published(JdbcTemplate db, UUID stage, List<AuctionLot> lots) {
        write(db, null, stage, lots);
    }

    private static void write(JdbcTemplate db, UUID event, UUID stage, List<AuctionLot> lots) {
        if (lots.isEmpty()) return;
        boolean draft = event != null;
        String table = draft ? "event_draft_auction_lots" : "event_version_auction_lots";
        String columns = draft ? "event_id,stage_id,id,position,title,description,reward,start_price,image_id"
            : "stage_id,id,position,title,description,reward,start_price,image_id";
        String row = draft ? "(?,?,?,?,?,?,?,?,?)" : "(?,?,?,?,?,?,?,?)";
        var args = new ArrayList<Object>();
        for (int i = 0; i < lots.size(); i++) {
            var lot = lots.get(i);
            if (draft) args.add(event);
            args.add(stage);
            args.add(draft ? lot.id() : UUID.randomUUID());
            args.add(i);
            args.add(lot.title());
            args.add(lot.description());
            args.add(lot.reward());
            args.add(lot.startPrice());
            args.add(lot.imageId());
        }
        // Only fixed SQL identifiers are interpolated; lot data is parameterized.
        db.update("INSERT INTO " + table + " (" + columns + ") VALUES "
            + String.join(",", Collections.nCopies(lots.size(), row)), args.toArray());
    }
}
