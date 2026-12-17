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

record QuizQuestion(List<?> question, List<?> answer, List<Option> options) {
    private static final Set<String> TEXT_FIELDS = Set.of("text", "content", "data", "doc", "items", "rows");
    private static final Set<String> LEGACY_BLOCKS = Set.of("text", "list", "table");
    private static final Set<String> EDITOR_NODES = Set.of("paragraph", "heading", "blockquote", "text", "codeBlock",
        "bulletList", "orderedList", "listItem", "table", "tableRow", "tableCell", "tableHeader", "hardBreak",
        "horizontalRule", "answerDivider");

    static QuizQuestion from(Card card, ObjectMapper json, String context) {
        return build(card, json, context, false);
    }

    static QuizQuestion fromJeopardy(Card card, ObjectMapper json, String context) {
        return build(card, json, context, true);
    }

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

    private static List<?> copySide(CardSide side, ObjectMapper json) {
        return side == null || side.getBlocks() == null ? List.of() : json.convertValue(side.getBlocks(), List.class);
    }

    private static boolean isRichText(List<?> blocks) {
        return !blocks.isEmpty() && blocks.getFirst() instanceof Map<?, ?> first && "richText".equals(first.get("type"));
    }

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

    private static List<?> richTextSide(List<?> nodes) {
        if (nodes.isEmpty()) return List.of();
        return List.of(Map.of("type", "richText", "data", Map.of("doc", Map.of("type", "doc", "content", nodes))));
    }

    private static boolean isEditorNode(Object value) {
        if (!(value instanceof Map<?, ?> node) || !(node.get("type") instanceof String type) || !EDITOR_NODES.contains(type)) {
            return false;
        }
        if ("text".equals(type) && !(node.get("text") instanceof String)) return false;
        Object children = node.get("content");
        return children == null || children instanceof List<?> nodes && nodes.stream().allMatch(QuizQuestion::isEditorNode);
    }

    private static Content legacySides(List<?> front, List<?> back, String context) {
        if (!front.stream().allMatch(QuizQuestion::isLegacyBlock) || !back.stream().allMatch(QuizQuestion::isLegacyBlock)) {
            throw new IllegalArgumentException(context + "Откройте и сохраните карточку заново");
        }
        if (!hasText(back) && front.stream().anyMatch(QuizQuestion::hasLegacyDivider)) {
            throw new IllegalArgumentException(context + "Разделите вопрос и ответ в редакторе и сохраните карточку");
        }
        return new Content(front, back);
    }

    private static boolean isLegacyBlock(Object value) {
        return value instanceof Map<?, ?> block && block.get("type") instanceof String type && LEGACY_BLOCKS.contains(type);
    }

    private static boolean hasLegacyDivider(Object value) {
        var block = (Map<?, ?>) value;
        return "text".equals(block.get("type")) && block.get("content") instanceof String text
            && (text.contains("->") || text.contains("→") || text.contains("\u2063") || text.startsWith("↳ "));
    }

    private static boolean containsMedia(Object value) {
        if (value instanceof Map<?, ?> map) {
            Object type = map.get("type");
            return "image".equals(type) || "file".equals(type) || map.get("fileId") != null || map.get("url") != null
                || map.values().stream().anyMatch(QuizQuestion::containsMedia);
        }
        return value instanceof List<?> list && list.stream().anyMatch(QuizQuestion::containsMedia);
    }

    static boolean hasText(Object value) {
        if (value instanceof Map<?, ?> map) {
            return TEXT_FIELDS.stream().anyMatch(field -> hasText(map.get(field)));
        }
        if (value instanceof List<?> list) return list.stream().anyMatch(QuizQuestion::hasText);
        return value instanceof String text && !text.isBlank();
    }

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

    record Option(String text, boolean correct) {}

    private record Content(List<?> question, List<?> answer) {}
}
