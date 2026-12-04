-- Keep V3 in Flyway history. Abort rather than destroy unexpected game data.
DO $$
DECLARE
    game_tables constant text[] := ARRAY[
        'media_assets',
        'events',
        'event_versions',
        'stages',
        'stage_setting_visibility',
        'rank_modifiers',
        'leader_reduction_rules',
        'quiz_settings',
        'jeopardy_settings',
        'market_settings',
        'auction_settings',
        'case_settings',
        'roulette_settings',
        'question_categories',
        'questions',
        'answer_choices',
        'question_images',
        'market_prompts',
        'market_outcomes',
        'game_effects',
        'auction_lots',
        'case_sectors',
        'roulette_sectors',
        'roulette_bet_options',
        'roulette_option_sectors',
        'game_sessions',
        'session_players',
        'session_stages',
        'game_rounds',
        'game_commands',
        'question_rounds',
        'question_votes',
        'buzzer_presses',
        'player_answers',
        'market_rounds',
        'market_bets',
        'auction_rounds',
        'auction_bids',
        'case_rounds',
        'case_draws',
        'roulette_rounds',
        'roulette_bets',
        'leader_reduction_draws',
        'score_operations',
        'score_entries',
        'player_rewards'
    ];
    qualified_tables text;
    table_name text;
    contains_rows boolean;
BEGIN
    SELECT string_agg(format('%I.%I', current_schema(), name), ', ')
      INTO qualified_tables
      FROM unnest(game_tables) AS tables(name);

    EXECUTE 'LOCK TABLE ' || qualified_tables || ' IN ACCESS EXCLUSIVE MODE';
    FOREACH table_name IN ARRAY game_tables LOOP
        EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I.%I)', current_schema(), table_name)
           INTO contains_rows;
        IF contains_rows THEN
            RAISE EXCEPTION 'Cannot remove game storage: table % contains data', table_name;
        END IF;
    END LOOP;

    -- Drop the group together so internal foreign keys need no CASCADE.
    EXECUTE 'DROP TABLE ' || qualified_tables;
END;
$$;

DROP FUNCTION guard_event_version(), guard_game_content(),
    require_draft_game_content(text, bigint), guard_game_session_version();

DROP TYPE card_side, version_status, stage_type, session_status, progress_status,
    round_status, question_selection, bid_step_type, auction_turn_mode, dispute_method,
    no_bid_action, rank_origin, point_basis, effect_type, command_status, score_reason;
