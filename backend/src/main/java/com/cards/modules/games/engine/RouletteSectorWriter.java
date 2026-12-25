package com.cards.modules.games.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Записывает веса секторов рулетки одним SQL-запросом в таблицы черновиков
 * и опубликованных версий. Числа секторов (0–36) вычисляются порядковыми
 * номерами строк переданного списка весов через {@code unnest(...) WITH ORDINALITY}.
 *
 * <p>Инвариант: размер {@code weights} должен быть ровно 37 — столько фиксированных
 * плейсхолдеров подготовлено в {@link #WEIGHTS}; имена таблиц и колонок фиксированы,
 * параметризуется только данных, поэтому SQL-инъекция через них исключена.
 */
final class RouletteSectorWriter {
    private static final String WEIGHTS = String.join(",", Collections.nCopies(37, "?"));

    /** Утилитарный класс: создание экземпляров запрещено, все операции статические. */
    private RouletteSectorWriter() {}

    /**
     * Записывает веса секторов черновика мероприятия в {@code event_draft_roulette_sectors}.
     *
     * @param db      шаблон JdbcTemplate для выполнения запроса
     * @param event   идентификатор мероприятия (владелец черновика)
     * @param stage   идентификатор этапа черновика
     * @param weights веса секторов 0–36; должен содержать ровно 37 элементов
     * @throws org.springframework.dao.DataAccessException при ошибке записи в БД
     */
    static void draft(JdbcTemplate db, UUID event, UUID stage, List<Integer> weights) {
        write(db, "event_draft_roulette_sectors", "event_id, stage_id, number, weight", "?, ?,", List.of(event, stage), weights);
    }

    /**
     * Записывает веса секторов опубликованной версии этапа в {@code event_version_roulette_sectors}.
     *
     * @param db      шаблон JdbcTemplate для выполнения запроса
     * @param stage   идентификатор этапа опубликованной версии
     * @param weights веса секторов 0–36; должен содержать ровно 37 элементов
     * @throws org.springframework.dao.DataAccessException при ошибке записи в БД
     */
    static void published(JdbcTemplate db, UUID stage, List<Integer> weights) {
        write(db, "event_version_roulette_sectors", "stage_id, number, weight", "?,", List.of(stage), weights);
    }

    /**
     * Общий исполнитель записи: собирает аргументы (ключи, затем веса) и вставляет
     * строки одним {@code INSERT ... SELECT} из массива весов.
     *
     * @param db      шаблон JdbcTemplate для выполнения запроса
     * @param table   имя целевой таблицы (фиксированное, не пользовательский ввод)
     * @param columns список колонок таблицы (фиксированный)
     * @param ids     SQL-фрагмент плейсхолдеров для ключевых колонок с запятыми
     * @param keys    значения ключевых колонок (event и/или stage), идут в запросе первыми
     * @param weights веса секторов; подставляются как данные через плейсхолдеры {@link #WEIGHTS}
     * @throws org.springframework.dao.DataAccessException при ошибке записи в БД
     */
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
