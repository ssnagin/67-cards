package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels.AuctionLot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Сохраняет лоты аукциона одним многострочным {@code INSERT}: в таблицу черновиков
 * мероприятия или в таблицу неизменяемого снимка опубликованной версии. Порядок лота
 * (position) равен его индексу в переданном списке; имена таблиц и колонок фиксированы,
 * параметризуется только данных, поэтому SQL-инъекция исключена.
 */
final class AuctionLotWriter {
    /** Утилитарный класс: создание экземпляров запрещено, все операции статические. */
    private AuctionLotWriter() {}

    /**
     * Записывает лоты черновика мероприятия в {@code event_draft_auction_lots}.
     * Пустой список — операция игнорируется.
     *
     * @param db    шаблон JdbcTemplate для выполнения запроса
     * @param event идентификатор мероприятия (владелец черновика)
     * @param stage идентификатор этапа черновика
     * @param lots  лоты в порядке их следования; {@code id} берётся из лота как есть
     * @throws org.springframework.dao.DataAccessException при ошибке записи в БД
     */
    static void draft(JdbcTemplate db, UUID event, UUID stage, List<AuctionLot> lots) {
        write(db, event, stage, lots);
    }

    /**
     * Записывает неизменяемый снимок лотов опубликованной версии в
     * {@code event_version_auction_lots}. Пустой список — операция игнорируется.
     *
     * @param db    шаблон JdbcTemplate для выполнения запроса
     * @param stage идентификатор этапа опубликованной версии
     * @param lots  лоты в порядке их следования; вместо {@code id} каждого лота
     *              генерируется новый случайный UUID
     * @throws org.springframework.dao.DataAccessException при ошибке записи в БД
     */
    static void published(JdbcTemplate db, UUID stage, List<AuctionLot> lots) {
        write(db, null, stage, lots);
    }

    /**
     * Общий исполнитель записи: при пустом списке делает ничего, иначе выбирает
     * целевую таблицу по режиму ({@code event != null} — черновик) и вставляет все
     * лоты одним запросом. Идентификаторы в SQL фиксированы, данные лотов
     * параметризованы.
     *
     * @param db    шаблон JdbcTemplate для выполнения запроса
     * @param event идентификатор мероприятия для черновика; {@code null} для опубликованного снимка
     * @param stage идентификатор этапа
     * @param lots  лоты для записи; порядок списка определяет {@code position}
     * @throws org.springframework.dao.DataAccessException при ошибке записи в БД
     */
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
