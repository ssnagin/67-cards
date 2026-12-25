package com.cards.modules.games.engine;

import com.cards.modules.games.persistence.PlayRepository;
import java.util.LinkedHashMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Тесты пакетной записи начислений викторины в PlayRepository: разбиение
 * на пачки по 500 игроков, отсутствие пустой вставки и ON CONFLICT DO NOTHING.
 */
class QuizScoreBatchTest {
    /** Проверяет, что 500 и 1000 игроков дают одну и две полные вставки без пустого хвоста. */
    @Test
    void fullBatchesDoNotCreateEmptyTrailingInsert() {
        var db = mock(JdbcTemplate.class);
        var repository = new PlayRepository(db, null);
        UUID session = UUID.randomUUID(), round = UUID.randomUUID();
        var amounts = new LinkedHashMap<UUID, Long>();
        for (long i = 0; i < 500; i++) amounts.put(UUID.randomUUID(), i);
        repository.quizScores(session, round, amounts);
        var first = mockingDetails(db).getInvocations().stream().filter(call -> call.getMethod().getName().equals("update")).toList();
        assertThat(first).hasSize(1);
        assertThat((Object[]) first.getFirst().getRawArguments()[1]).hasSize(2_000);

        clearInvocations(db);
        for (long i = 0; i < 500; i++) amounts.put(UUID.randomUUID(), i);
        repository.quizScores(session, round, amounts);
        var second = mockingDetails(db).getInvocations().stream().filter(call -> call.getMethod().getName().equals("update")).toList();
        assertThat(second).hasSize(2);
        second.forEach(call -> assertThat((Object[]) call.getRawArguments()[1]).hasSize(2_000));
    }

    /** Проверяет отсутствие запросов для пустой карты, разбиение 501 игрока и защиту от дублей. */
    @Test
    void boundsBatchSizeAndSkipsEmptyInput() {
        var db = mock(JdbcTemplate.class);
        var repository = new PlayRepository(db, null);
        UUID session = UUID.randomUUID(), round = UUID.randomUUID();
        repository.quizScores(session, round, java.util.Map.of());
        verifyNoInteractions(db);

        var amounts = new LinkedHashMap<UUID, Long>();
        for (long i = 0; i < 501; i++) amounts.put(UUID.randomUUID(), i);
        repository.quizScores(session, round, amounts);
        var calls = mockingDetails(db).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("update")).toList();
        assertThat(calls).hasSize(2);
        assertThat((Object[]) calls.get(0).getRawArguments()[1]).hasSize(2_000);
        assertThat((Object[]) calls.get(1).getRawArguments()[1]).hasSize(4);
        assertThat((String) calls.get(0).getArgument(0)).endsWith("ON CONFLICT DO NOTHING");
    }
}
