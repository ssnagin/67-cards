package com.cards.modules.games.engine;

import com.cards.modules.games.model.GameModels.CaseSector;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Сохраняет снимок упорядоченных секторов кейса одним SQL-запросом — в таблицу
 * черновика ({@code event_draft_case_sectors}) или опубликованной версии
 * ({@code event_version_case_sectors}) в зависимости от режима вызова.
 *
 * <p>Инварианты: пустой список — это no-op, запрос не выполняется; позиция
 * сектора определяется порядком в списке; имена таблиц и колонок — фиксированные
 * константы, данные всегда передаются параметрами, поэтому SQL-инъекция исключена.
 */
final class CaseSectorWriter {
    /** Утилитарный класс: создание экземпляров запрещено, все операции статические. */
    private CaseSectorWriter() {}

    /**
     * Записывает секторы кейса черновика мероприятия в {@code event_draft_case_sectors}.
     * Идентификаторы секторов сохраняются из снимка; позиция определяется порядком списка.
     *
     * @param db      шаблон JdbcTemplate для выполнения запроса
     * @param event   идентификатор мероприятия (владелец черновика)
     * @param stage   идентификатор этапа черновика
     * @param sectors секторы кейса; пустой список — no-op
     * @throws org.springframework.dao.DataAccessException при ошибке записи в БД
     */
    static void draft(JdbcTemplate db, UUID event, UUID stage, List<CaseSector> sectors) {
        write(db, event, stage, sectors);
    }

    /**
     * Записывает секторы кейса опубликованной версии в {@code event_version_case_sectors}.
     * Идентификаторы секторов генерируются заново ({@code UUID.randomUUID()});
     * позиция определяется порядком списка.
     *
     * @param db      шаблон JdbcTemplate для выполнения запроса
     * @param stage   идентификатор этапа опубликованной версии
     * @param sectors секторы кейса; пустой список — no-op
     * @throws org.springframework.dao.DataAccessException при ошибке записи в БД
     */
    static void published(JdbcTemplate db, UUID stage, List<CaseSector> sectors) {
        write(db, null, stage, sectors);
    }

    /**
     * Общий исполнитель: собирает аргументы всех секторов и вставляет строки одним
     * многозначным {@code INSERT}. При ненулевом {@code event} пишет в таблицу
     * черновика (с колонкой {@code event_id}), иначе — в таблицу опубликованной версии.
     *
     * @param db      шаблон JdbcTemplate для выполнения запроса
     * @param event   идентификатор мероприятия; ненулевой означает режим черновика
     * @param stage   идентификатор этапа
     * @param sectors секторы кейса; пустой список — no-op
     * @throws org.springframework.dao.DataAccessException при ошибке записи в БД
     */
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
