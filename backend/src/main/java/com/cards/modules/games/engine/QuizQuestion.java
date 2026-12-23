package com.cards.modules.games.engine;

import com.cards.modules.content.card.Card;
import com.cards.modules.content.card.CardSide;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Разобранный и нормализованный вопрос карточки для публичного снимка: блоки вопроса,
 * блоки ответа и варианты ответа для игр с выбором. Собирается из {@link Card} при
 * публикации ({@link GameVersionWriter}) и сериализуется в {@code event_version_questions}.
 * Инварианты видности: до раскрытия раунда публична только часть вопроса, ответ хранится
 * в снимке, но не показывается до раскрытия; вложения (картинки, файлы) в вопросах
 * запрещены и приводят к ошибке публикации.
 *
 * @param question блоки вопроса; непустота проверяется при разборе
 * @param answer   блоки ответа; в режиме джердепди обязательны, иначе пустой список
 * @param options  варианты ответа с отметкой правильных; пустой список для джердепди
 */
record QuizQuestion(List<?> question, List<?> answer, List<Option> options) {
    private static final Set<String> TEXT_FIELDS = Set.of("text", "content", "data", "doc", "items", "rows");
    private static final Set<String> LEGACY_BLOCKS = Set.of("text", "list", "table");
    private static final Set<String> EDITOR_NODES = Set.of("paragraph", "heading", "blockquote", "text", "codeBlock",
        "bulletList", "orderedList", "listItem", "table", "tableRow", "tableCell", "tableHeader", "hardBreak",
        "horizontalRule", "answerDivider");

    /**
     * Разбирает карточку в обычный вопрос с вариантами ответа (игра «викторина»).
     *
     * @param card    карточка-источник с сторонами вопроса и ответа
     * @param json    JSON-маппер для разбора блоков сторон
     * @param context префикс с названием коллекции и номером карточки для сообщений об ошибках
     * @return разобранный вопрос с вариантами ответа
     * @throws IllegalArgumentException если карточка пуста, содержит вложения или варианты невалидны
     */
    static QuizQuestion from(Card card, ObjectMapper json, String context) {
        return build(card, json, context, false);
    }

    /**
     * Разбирает карточку в вопрос режима джердепди: ответ обязателен, варианты не возвращаются.
     *
     * @param card    карточка-источник с сторонами вопроса и ответа
     * @param json    JSON-маппер для разбора блоков сторон
     * @param context префикс с названием коллекции и номером карточки для сообщений об ошибках
     * @return разобранный вопрос без вариантов ответа
     * @throws IllegalArgumentException если карточка пуста, содержит вложения или не заполнен ответ
     */
    static QuizQuestion fromJeopardy(Card card, ObjectMapper json, String context) {
        return build(card, json, context, true);
    }

    /**
     * Общий разбор сторон карточки: копирует блоки, отклоняет вложения, делит документ
     * на вопрос и ответ и валидирует обязательность полей в зависимости от режима.
     *
     * @param card     карточка-источник
     * @param json     JSON-маппер для разбора блоков сторон
     * @param context  префикс сообщений об ошибках публикации
     * @param jeopardy {@code true} для джердепди (ответ обязателен, варианты не возвращаются)
     * @return собранный вопрос
     * @throws IllegalArgumentException при вложениях, пустом вопросе, невалидном документе
     *         или пустом ответе в джердепди
     */
    private static QuizQuestion build(Card card, ObjectMapper json, String context, boolean jeopardy) {
        List<?> front = copySide(card.getFront(), json);
        List<?> back = copySide(card.getBack(), json);
        if (containsMedia(front) || containsMedia(back)) {
            throw new IllegalArgumentException(context + "Публикация карточек с вложениями пока недоступна");
        }

        // The current editor stores both sides in one Tiptap document. Only the prompt is public before reveal.
        Content sides = isRichText(front) ? splitDocument(front, back, context) : legacySides(front, back, context);
        if (!hasText(sides.question())) {
            throw new IllegalArgumentException(context + "Заполните вопрос");
        }
        if (!jeopardy) return new QuizQuestion(sides.question(), sides.answer(), choices(card, context));
        List<?> answer = sides.answer();
        if (!hasText(answer) && card.getQuizOptions() != null) {
            // Preserve answers authored in older choice-based game collections.
            var correct = choices(card, context).stream().filter(Option::correct).map(Option::text).toList();
            if (!correct.isEmpty()) answer = List.of(Map.of("type", "text", "content", String.join(", ", correct)));
        }
        if (!hasText(answer)) throw new IllegalArgumentException(context + "Заполните ответ");
        return new QuizQuestion(sides.question(), answer, List.of());
    }

    /**
     * Копирует блоки стороны карточки в обычный список для разбора.
     *
     * @param side сторона карточки ({@code null} допустима)
     * @param json JSON-маппер для преобразования блоков
     * @return список блоков; пустой список, если сторона или её блоки равны {@code null}
     */
    private static List<?> copySide(CardSide side, ObjectMapper json) {
        return side == null || side.getBlocks() == null ? List.of() : json.convertValue(side.getBlocks(), List.class);
    }

    /**
     * Определяет, является ли сторона документом современного редактора (Tiptap):
     * первый блок имеет тип {@code richText}.
     *
     * @param blocks блоки стороны карточки
     * @return {@code true}, если сторона представляет собой richText-документ
     */
    private static boolean isRichText(List<?> blocks) {
        return !blocks.isEmpty() && blocks.getFirst() instanceof Map<?, ?> first && "richText".equals(first.get("type"));
    }

    /**
     * Делит единый Tiptap-документ на вопрос и ответ по первому разделителю
     * ({@code horizontalRule} или {@code answerDivider}). Инвариант: документ должен
     * состоять ровно из одного блока {@code richText} с допустимыми узлами редактора;
     * при нарушении структуры публикация прерывается.
     *
     * @param front  блоки стороны вопроса (ожидаётся один richText-блок)
     * @param back   блоки стороны ответа (должны быть пустыми)
     * @param context префикс сообщений об ошибках публикации
     * @return вопрос и ответ как блоки richText
     * @throws IllegalArgumentException если структура документа не распознана
     */
    private static Content splitDocument(List<?> front, List<?> back, String context) {
        if (front.size() != 1 || hasText(back) || !(front.getFirst() instanceof Map<?, ?> block)
            || !(block.get("data") instanceof Map<?, ?> data) || !(data.get("doc") instanceof Map<?, ?> doc)
            || !"doc".equals(doc.get("type")) || !(doc.get("content") instanceof List<?> nodes)
            || !nodes.stream().allMatch(QuizQuestion::isEditorNode)) {
            throw new IllegalArgumentException(context + "Откройте и сохраните карточку заново");
        }

        for (int index = 0; index < nodes.size(); index++) {
            Object type = ((Map<?, ?>) nodes.get(index)).get("type");
            if ("horizontalRule".equals(type) || "answerDivider".equals(type)) {
                return new Content(richTextSide(nodes.subList(0, index)), richTextSide(nodes.subList(index + 1, nodes.size())));
            }
        }
        return new Content(richTextSide(nodes), List.of());
    }

    /**
     * Оборачивает список узлов документа обратно в блок {@code richText} для снимка.
     *
     * @param nodes узлы документа; пустой список допустим
     * @return список из одного richText-блока либо пустой список
     */
    private static List<?> richTextSide(List<?> nodes) {
        if (nodes.isEmpty()) return List.of();
        return List.of(Map.of("type", "richText", "data", Map.of("doc", Map.of("type", "doc", "content", nodes))));
    }

    /**
     * Рекурсивно проверяет, что узел принадлежит известным типам редактора и его
     * вложенные узлы также корректны; для текстовых узлов поле {@code text}
     * обязано быть строкой.
     *
     * @param value проверяемое значение узла документа
     * @return {@code true}, если узел допустим
     */
    private static boolean isEditorNode(Object value) {
        if (!(value instanceof Map<?, ?> node) || !(node.get("type") instanceof String type) || !EDITOR_NODES.contains(type)) {
            return false;
        }
        if ("text".equals(type) && !(node.get("text") instanceof String)) return false;
        Object children = node.get("content");
        return children == null || children instanceof List<?> nodes && nodes.stream().allMatch(QuizQuestion::isEditorNode);
    }

    /**
     * Разбирает стороны карточки в старом («легаси») формате: блоки {@code text},
     * {@code list}, {@code table}. Инварианты: все блоки обоих сторон должны быть
     * легаси-типов; если ответ пуст, вопрос не должен содержать легаси-разделителя
     * ({@code ->}, {@code →}, {@code ↳}), иначе граница вопроса и ответа неоднозначна.
     *
     * @param front   блоки стороны вопроса
     * @param back    блоки стороны ответа
     * @param context префикс сообщений об ошибках публикации
     * @return вопрос и ответ как исходные блоки
     * @throws IllegalArgumentException если формат сторон не распознан или найден легаси-разделитель
     */
    private static Content legacySides(List<?> front, List<?> back, String context) {
        if (!front.stream().allMatch(QuizQuestion::isLegacyBlock) || !back.stream().allMatch(QuizQuestion::isLegacyBlock)) {
            throw new IllegalArgumentException(context + "Откройте и сохраните карточку заново");
        }
        if (!hasText(back) && front.stream().anyMatch(QuizQuestion::hasLegacyDivider)) {
            throw new IllegalArgumentException(context + "Разделите вопрос и ответ в редакторе и сохраните карточку");
        }
        return new Content(front, back);
    }

    /**
     * Проверяет, является ли значение блоком старого формата ({@code text}, {@code list},
     * {@code table}).
     *
     * @param value проверяемое значение блока
     * @return {@code true}, если блок относится к легаси-формату
     */
    private static boolean isLegacyBlock(Object value) {
        return value instanceof Map<?, ?> block && block.get("type") instanceof String type && LEGACY_BLOCKS.contains(type);
    }

    /**
     * Определяет легаси-разделитель вопроса и ответа в текстовом блоке: маркеры
     * {@code ->}, {@code →}, невидимый разделитель или префикс {@code "↳ "}.
     *
     * @param value проверяемое значение блока
     * @return {@code true}, если блок содержит легаси-разделитель
     */
    private static boolean hasLegacyDivider(Object value) {
        var block = (Map<?, ?>) value;
        return "text".equals(block.get("type")) && block.get("content") instanceof String text
            && (text.contains("->") || text.contains("→") || text.contains("\u2063") || text.startsWith("↳ "));
    }

    /**
     * Рекурсивно ищет вложения (изображения, файлы, ссылки) в блоках вопроса и ответа.
     * Публичные снимки не поддерживают медиа, поэтому наличие вложений прерывает
     * публикацию карточки.
     *
     * @param value проверяемое значение (карта, список или скаляр)
     * @return {@code true}, если найдено вложение
     */
    private static boolean containsMedia(Object value) {
        if (value instanceof Map<?, ?> map) {
            Object type = map.get("type");
            return "image".equals(type) || "file".equals(type) || map.get("fileId") != null || map.get("url") != null
                || map.values().stream().anyMatch(QuizQuestion::containsMedia);
        }
        return value instanceof List<?> list && list.stream().anyMatch(QuizQuestion::containsMedia);
    }

    /**
     * Рекурсивно определяет, содержит ли значение хоть какой-то текст: проверяет
     * известные текстовые поля ({@code text}, {@code content}, {@code data}, {@code doc},
     * {@code items}, {@code rows}) и вложенные списки; строка считается текстом,
     * если не состоит из одних пробелов.
     *
     * @param value проверяемое значение
     * @return {@code true}, если найден непустой текст
     */
    static boolean hasText(Object value) {
        if (value instanceof Map<?, ?> map) {
            return TEXT_FIELDS.stream().anyMatch(field -> hasText(map.get(field)));
        }
        if (value instanceof List<?> list) return list.stream().anyMatch(QuizQuestion::hasText);
        return value instanceof String text && !text.isBlank();
    }

    /**
     * Собирает варианты ответа из карточки. Инварианты валидации: должно быть минимум
     * два непустых варианта, индексы правильных вариантов допустимы, тексты вариантов
     * различаются без учёта регистра и крайних пробелов. Пустые варианты пропускаются.
     *
     * @param card    карточка с вариантами ({@code quizOptions}) и правильными индексами
     * @param context префикс сообщений об ошибках публикации
     * @return отобранные и очищенные варианты ответа
     * @throws IllegalArgumentException если вариантов меньше двух, они дублируются
     *         или индексы правильных ответов невалидны
     */
    private static List<Option> choices(Card card, String context) {
        List<String> options = card.getQuizOptions();
        Set<Integer> correct = card.getCorrectOptions() == null
            ? (card.getCorrectOption() == null ? Set.of() : Set.of(card.getCorrectOption()))
            : new HashSet<>(card.getCorrectOptions());
        String missing = context + "Заполните два варианта и отметьте правильный";
        if (options == null || correct.isEmpty() || correct.stream().anyMatch(i -> i == null || i < 0 || i >= options.size() || options.get(i) == null || options.get(i).isBlank())) {
            throw new IllegalArgumentException(missing);
        }

        var result = new ArrayList<Option>();
        var seen = new HashSet<String>();
        for (int index = 0; index < options.size(); index++) {
            String text = options.get(index);
            if (text == null || text.isBlank()) continue;
            if (!seen.add(text.strip().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException(context + "Варианты ответа должны различаться");
            }
            result.add(new Option(text.strip(), correct.contains(index)));
        }
        if (result.size() < 2) throw new IllegalArgumentException(missing);
        return result;
    }

    /**
     * Вариант ответа игрока.
     *
     * @param text    текст варианта без крайних пробелов
     * @param correct {@code true}, если вариант отмечен правильным
     */
    record Option(String text, boolean correct) {}

    /**
     * Промежуточный результат разбора: вопрос и ответ как списки блоков.
     *
     * @param question блоки вопроса
     * @param answer   блоки ответа; пустой список, если ответ отсутствует или ещё не выведен из вариантов
     */
    private record Content(List<?> question, List<?> answer) {}
}
