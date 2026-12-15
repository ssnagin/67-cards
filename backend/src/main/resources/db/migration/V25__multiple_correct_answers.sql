-- Preserve published questions and old single-choice receipts while enabling multiple answers.
DROP INDEX event_version_one_correct_option_idx;
ALTER TABLE event_version_questions ADD COLUMN answer_rule text NOT NULL DEFAULT 'ANY' CHECK (answer_rule IN ('ANY', 'ALL'));
ALTER TABLE game_quiz_answers ADD COLUMN option_positions integer[];
ALTER TABLE game_quiz_answers ADD COLUMN correct boolean;
UPDATE game_quiz_answers a SET option_positions=ARRAY[a.option_position], correct=o.correct FROM game_rounds r JOIN event_version_options o ON o.question_id=r.question_id WHERE r.id=a.round_id AND o.position=a.option_position;
ALTER TABLE game_jeopardy_answers ADD COLUMN option_positions integer[];
UPDATE game_jeopardy_answers SET option_positions=ARRAY[option_position] WHERE option_position IS NOT NULL;
