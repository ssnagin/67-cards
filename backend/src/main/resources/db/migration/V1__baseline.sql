-- Baseline schema for 67 Cards.
-- Single squashed baseline (accounts, content, events, lobby, live games: quiz, jeopardy, market, auction, roulette, case).
-- Objects are intentionally unqualified so Flyway applies them to the schema selected by its configuration.
-- Never edit this file after it has been applied to a database: add a new V2__*.sql migration instead.
--
-- PostgreSQL database dump
--


-- Dumped from database version 18.6
-- Dumped by pg_dump version 18.6

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: demo_installation; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE demo_installation (
    name character varying(32) NOT NULL,
    user_id bigint NOT NULL,
    deck_id character varying(24),
    event_id uuid NOT NULL,
    completed boolean DEFAULT false NOT NULL
);


--
-- Name: event_draft_auction_lots; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_auction_lots (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    id uuid NOT NULL,
    "position" integer NOT NULL,
    title character varying(200) NOT NULL,
    description text NOT NULL,
    reward text NOT NULL,
    start_price bigint NOT NULL,
    image_id uuid,
    CONSTRAINT event_draft_auction_lots_position_check CHECK (("position" >= 0)),
    CONSTRAINT event_draft_auction_lots_start_price_check CHECK ((start_price >= 0))
);


--
-- Name: event_draft_auction_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_auction_settings (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    seconds integer NOT NULL,
    minimum_step integer NOT NULL,
    extension_seconds integer NOT NULL,
    close_mode text DEFAULT 'TIMED'::text NOT NULL,
    step_type text DEFAULT 'LINEAR'::text NOT NULL,
    dispute_method text DEFAULT 'HIGHEST_BID'::text NOT NULL,
    no_bid_action text DEFAULT 'SKIP'::text NOT NULL,
    CONSTRAINT event_draft_auction_settings_close_mode_check CHECK ((close_mode = ANY (ARRAY['TIMED'::text, 'HOST'::text]))),
    CONSTRAINT event_draft_auction_settings_dispute_method_check CHECK ((dispute_method = 'HIGHEST_BID'::text)),
    CONSTRAINT event_draft_auction_settings_extension_seconds_check CHECK (((extension_seconds >= 0) AND (extension_seconds <= 3600))),
    CONSTRAINT event_draft_auction_settings_minimum_step_check CHECK (((minimum_step >= 1) AND (minimum_step <= 1000000))),
    CONSTRAINT event_draft_auction_settings_no_bid_action_check CHECK ((no_bid_action = 'SKIP'::text)),
    CONSTRAINT event_draft_auction_settings_seconds_check CHECK (((seconds >= 1) AND (seconds <= 3600))),
    CONSTRAINT event_draft_auction_settings_step_type_check CHECK ((step_type = ANY (ARRAY['LINEAR'::text, 'EXPONENTIAL'::text])))
);


--
-- Name: event_draft_case_sectors; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_case_sectors (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    id uuid NOT NULL,
    "position" integer NOT NULL,
    title text NOT NULL,
    weight integer NOT NULL,
    kind text NOT NULL,
    amount bigint,
    min_percent integer,
    max_percent integer,
    CONSTRAINT event_draft_case_sectors_check CHECK ((((kind = 'POINTS'::text) AND ((amount >= '-1000000000'::integer) AND (amount <= 1000000000)) AND (min_percent IS NULL) AND (max_percent IS NULL)) OR ((kind = 'PERCENT'::text) AND (amount IS NULL) AND ((min_percent >= '-100'::integer) AND (min_percent <= 1000)) AND ((max_percent >= min_percent) AND (max_percent <= 1000))))),
    CONSTRAINT event_draft_case_sectors_kind_check CHECK ((kind = ANY (ARRAY['POINTS'::text, 'PERCENT'::text]))),
    CONSTRAINT event_draft_case_sectors_position_check CHECK (("position" >= 0)),
    CONSTRAINT event_draft_case_sectors_title_check CHECK (((length(btrim(title)) >= 1) AND (length(btrim(title)) <= 200))),
    CONSTRAINT event_draft_case_sectors_weight_check CHECK (((weight >= 0) AND (weight <= 1000000)))
);


--
-- Name: event_draft_case_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_case_settings (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    launch_mode text NOT NULL,
    CONSTRAINT event_draft_case_settings_launch_mode_check CHECK ((launch_mode = ANY (ARRAY['AUTO'::text, 'HOST'::text])))
);


--
-- Name: event_draft_jeopardy_categories; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_jeopardy_categories (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    id uuid NOT NULL,
    "position" integer NOT NULL,
    title character varying(200) NOT NULL,
    deck_id text NOT NULL,
    CONSTRAINT event_draft_jeopardy_categories_deck_id_check CHECK ((btrim(deck_id) <> ''::text)),
    CONSTRAINT event_draft_jeopardy_categories_position_check CHECK (("position" >= 0)),
    CONSTRAINT event_draft_jeopardy_categories_title_check CHECK ((btrim((title)::text) <> ''::text))
);


--
-- Name: event_draft_jeopardy_prices; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_jeopardy_prices (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    category_id uuid NOT NULL,
    source_card_id text NOT NULL,
    points integer NOT NULL,
    CONSTRAINT event_draft_jeopardy_prices_points_check CHECK (((points >= 1) AND (points <= 1000000))),
    CONSTRAINT event_draft_jeopardy_prices_source_card_id_check CHECK ((btrim(source_card_id) <> ''::text))
);


--
-- Name: event_draft_jeopardy_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_jeopardy_settings (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    seconds integer NOT NULL,
    wrong_penalty integer,
    answer_mode text DEFAULT 'MANUAL'::text NOT NULL,
    manual_bonus_percent integer DEFAULT 100 NOT NULL,
    selection_mode text DEFAULT 'HOST'::text NOT NULL,
    vote_close_mode text DEFAULT 'ALL'::text NOT NULL,
    CONSTRAINT event_draft_jeopardy_settings_answer_mode_check CHECK ((answer_mode = ANY (ARRAY['MANUAL'::text, 'CHOICE'::text]))),
    CONSTRAINT event_draft_jeopardy_settings_manual_bonus_percent_check CHECK (((manual_bonus_percent >= 100) AND (manual_bonus_percent <= 1000))),
    CONSTRAINT event_draft_jeopardy_settings_seconds_check CHECK (((seconds >= 1) AND (seconds <= 3600))),
    CONSTRAINT event_draft_jeopardy_settings_selection_mode_check CHECK ((selection_mode = ANY (ARRAY['HOST'::text, 'VOTE'::text, 'ROUND_ROBIN'::text]))),
    CONSTRAINT event_draft_jeopardy_settings_vote_close_mode_check CHECK ((vote_close_mode = ANY (ARRAY['ALL'::text, 'HOST'::text]))),
    CONSTRAINT event_draft_jeopardy_settings_wrong_penalty_check CHECK (((wrong_penalty >= 0) AND (wrong_penalty <= 1000000)))
);


--
-- Name: event_draft_market_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_market_settings (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    question character varying(500) NOT NULL,
    outcome_a character varying(200) NOT NULL,
    outcome_b character varying(200) NOT NULL,
    seconds integer NOT NULL,
    min_bet integer NOT NULL,
    max_bet integer NOT NULL,
    allow_change boolean NOT NULL,
    show_pool boolean NOT NULL,
    no_winners text NOT NULL,
    no_winners_amount integer NOT NULL,
    no_bets text NOT NULL,
    no_bets_amount integer NOT NULL,
    image_id uuid,
    preset_outcome smallint,
    video_id uuid,
    CONSTRAINT event_draft_market_settings_check CHECK (((max_bet >= min_bet) AND (max_bet <= 1000000))),
    CONSTRAINT event_draft_market_settings_min_bet_check CHECK (((min_bet >= 0) AND (min_bet <= 1000000))),
    CONSTRAINT event_draft_market_settings_no_bets_amount_check CHECK (((no_bets_amount >= 0) AND (no_bets_amount <= 1000000))),
    CONSTRAINT event_draft_market_settings_no_bets_check CHECK ((no_bets = ANY (ARRAY['NONE'::text, 'REWARD'::text, 'PENALTY'::text]))),
    CONSTRAINT event_draft_market_settings_no_winners_amount_check CHECK (((no_winners_amount >= 0) AND (no_winners_amount <= 1000000))),
    CONSTRAINT event_draft_market_settings_no_winners_check CHECK ((no_winners = ANY (ARRAY['NONE'::text, 'RETURN'::text, 'REWARD'::text, 'PENALTY'::text]))),
    CONSTRAINT event_draft_market_settings_preset_outcome_check CHECK ((preset_outcome = ANY (ARRAY[0, 1]))),
    CONSTRAINT event_draft_market_settings_seconds_check CHECK (((seconds >= 1) AND (seconds <= 3600)))
);


--
-- Name: event_draft_quiz_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_quiz_settings (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    seconds integer NOT NULL,
    points integer NOT NULL,
    speed_bonus integer NOT NULL,
    wrong_penalty integer NOT NULL,
    CONSTRAINT event_draft_quiz_settings_points_check CHECK (((points >= 0) AND (points <= 1000000))),
    CONSTRAINT event_draft_quiz_settings_seconds_check CHECK (((seconds >= 1) AND (seconds <= 3600))),
    CONSTRAINT event_draft_quiz_settings_speed_bonus_check CHECK (((speed_bonus >= 0) AND (speed_bonus <= 1000000))),
    CONSTRAINT event_draft_quiz_settings_wrong_penalty_check CHECK (((wrong_penalty >= 0) AND (wrong_penalty <= 1000000)))
);


--
-- Name: event_draft_roulette_multipliers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_roulette_multipliers (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    kind text NOT NULL,
    multiplier numeric(8,2) NOT NULL,
    CONSTRAINT event_draft_roulette_multipliers_kind_check CHECK ((kind = ANY (ARRAY['NUMBER'::text, 'RED'::text, 'BLACK'::text, 'EVEN'::text, 'ODD'::text]))),
    CONSTRAINT event_draft_roulette_multipliers_multiplier_check CHECK (((multiplier >= (0)::numeric) AND (multiplier <= (1000)::numeric)))
);


--
-- Name: event_draft_roulette_sectors; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_roulette_sectors (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    number integer NOT NULL,
    weight integer NOT NULL,
    CONSTRAINT event_draft_roulette_sectors_number_check CHECK (((number >= 0) AND (number <= 36))),
    CONSTRAINT event_draft_roulette_sectors_weight_check CHECK (((weight >= 0) AND (weight <= 1000000)))
);


--
-- Name: event_draft_roulette_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_roulette_settings (
    event_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    seconds integer NOT NULL,
    min_bet bigint NOT NULL,
    max_bet bigint NOT NULL,
    CONSTRAINT event_draft_roulette_settings_check CHECK (((max_bet >= min_bet) AND (max_bet <= 1000000))),
    CONSTRAINT event_draft_roulette_settings_min_bet_check CHECK (((min_bet >= 1) AND (min_bet <= 1000000))),
    CONSTRAINT event_draft_roulette_settings_seconds_check CHECK (((seconds >= 1) AND (seconds <= 3600)))
);


--
-- Name: event_draft_stages; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_draft_stages (
    event_id uuid NOT NULL,
    id uuid NOT NULL,
    "position" integer NOT NULL,
    type text NOT NULL,
    title character varying(200) NOT NULL,
    deck_id text,
    CONSTRAINT event_draft_stages_position_check CHECK (("position" >= 0)),
    CONSTRAINT event_draft_stages_type_check CHECK ((type = ANY (ARRAY['QUIZ'::text, 'MARKET'::text, 'JEOPARDY'::text, 'AUCTION'::text, 'ROULETTE'::text, 'CASE'::text])))
);


--
-- Name: event_dynamic_balance; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_dynamic_balance (
    event_id uuid NOT NULL,
    enabled boolean DEFAULT false NOT NULL,
    reduction_enabled boolean DEFAULT false NOT NULL,
    lead_threshold_percent bigint,
    reduction_faces integer DEFAULT 1 NOT NULL,
    CONSTRAINT event_dynamic_balance_check CHECK (((NOT reduction_enabled) OR (lead_threshold_percent IS NOT NULL))),
    CONSTRAINT event_dynamic_balance_lead_threshold_percent_check CHECK (((lead_threshold_percent >= 0) AND (lead_threshold_percent <= 1000000000))),
    CONSTRAINT event_dynamic_balance_reduction_faces_check CHECK (((reduction_faces >= 1) AND (reduction_faces <= 6)))
);


--
-- Name: event_game_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_game_settings (
    event_id uuid NOT NULL,
    initial_balance integer NOT NULL,
    auto_advance_enabled boolean DEFAULT false NOT NULL,
    auto_advance_delay integer DEFAULT 10 NOT NULL,
    CONSTRAINT event_game_settings_auto_advance_delay_check CHECK (((auto_advance_delay >= 3) AND (auto_advance_delay <= 120))),
    CONSTRAINT event_game_settings_initial_balance_check CHECK (((initial_balance >= 0) AND (initial_balance <= 1000000)))
);


--
-- Name: event_rank_modifiers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_rank_modifiers (
    event_id uuid NOT NULL,
    "position" smallint NOT NULL,
    leader_penalty integer NOT NULL,
    trailing_bonus integer NOT NULL,
    CONSTRAINT event_rank_modifiers_leader_penalty_check CHECK (((leader_penalty >= 0) AND (leader_penalty <= 100))),
    CONSTRAINT event_rank_modifiers_position_check CHECK ((("position" >= 1) AND ("position" <= 3))),
    CONSTRAINT event_rank_modifiers_trailing_bonus_check CHECK (((trailing_bonus >= 0) AND (trailing_bonus <= 100)))
);


--
-- Name: event_version_auction_lots; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_auction_lots (
    id uuid NOT NULL,
    stage_id uuid NOT NULL,
    "position" integer NOT NULL,
    title character varying(200) NOT NULL,
    description text NOT NULL,
    reward text NOT NULL,
    start_price bigint NOT NULL,
    image_id uuid,
    CONSTRAINT event_version_auction_lots_position_check CHECK (("position" >= 0)),
    CONSTRAINT event_version_auction_lots_start_price_check CHECK ((start_price >= 0))
);


--
-- Name: event_version_auction_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_auction_settings (
    stage_id uuid NOT NULL,
    minimum_step integer NOT NULL,
    extension_seconds integer NOT NULL,
    close_mode text DEFAULT 'TIMED'::text NOT NULL,
    step_type text DEFAULT 'LINEAR'::text NOT NULL,
    dispute_method text DEFAULT 'HIGHEST_BID'::text NOT NULL,
    no_bid_action text DEFAULT 'SKIP'::text NOT NULL,
    CONSTRAINT event_version_auction_settings_close_mode_check CHECK ((close_mode = ANY (ARRAY['TIMED'::text, 'HOST'::text]))),
    CONSTRAINT event_version_auction_settings_dispute_method_check CHECK ((dispute_method = 'HIGHEST_BID'::text)),
    CONSTRAINT event_version_auction_settings_extension_seconds_check CHECK ((extension_seconds >= 0)),
    CONSTRAINT event_version_auction_settings_minimum_step_check CHECK ((minimum_step > 0)),
    CONSTRAINT event_version_auction_settings_no_bid_action_check CHECK ((no_bid_action = 'SKIP'::text)),
    CONSTRAINT event_version_auction_settings_step_type_check CHECK ((step_type = ANY (ARRAY['LINEAR'::text, 'EXPONENTIAL'::text])))
);


--
-- Name: event_version_case_sectors; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_case_sectors (
    id uuid NOT NULL,
    stage_id uuid NOT NULL,
    "position" integer NOT NULL,
    title text NOT NULL,
    weight integer NOT NULL,
    kind text NOT NULL,
    amount bigint,
    min_percent integer,
    max_percent integer,
    CONSTRAINT event_version_case_sectors_check CHECK ((((kind = 'POINTS'::text) AND ((amount >= '-1000000000'::integer) AND (amount <= 1000000000)) AND (min_percent IS NULL) AND (max_percent IS NULL)) OR ((kind = 'PERCENT'::text) AND (amount IS NULL) AND ((min_percent >= '-100'::integer) AND (min_percent <= 1000)) AND ((max_percent >= min_percent) AND (max_percent <= 1000))))),
    CONSTRAINT event_version_case_sectors_kind_check CHECK ((kind = ANY (ARRAY['POINTS'::text, 'PERCENT'::text]))),
    CONSTRAINT event_version_case_sectors_position_check CHECK (("position" >= 0)),
    CONSTRAINT event_version_case_sectors_title_check CHECK (((length(btrim(title)) >= 1) AND (length(btrim(title)) <= 200))),
    CONSTRAINT event_version_case_sectors_weight_check CHECK (((weight >= 0) AND (weight <= 1000000)))
);


--
-- Name: event_version_case_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_case_settings (
    stage_id uuid NOT NULL,
    launch_mode text NOT NULL,
    CONSTRAINT event_version_case_settings_launch_mode_check CHECK ((launch_mode = ANY (ARRAY['AUTO'::text, 'HOST'::text])))
);


--
-- Name: event_version_dynamic_balance; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_dynamic_balance (
    version_id uuid NOT NULL,
    enabled boolean DEFAULT false NOT NULL,
    reduction_enabled boolean DEFAULT false NOT NULL,
    lead_threshold_percent bigint,
    reduction_faces integer DEFAULT 1 NOT NULL,
    CONSTRAINT event_version_dynamic_balance_check CHECK (((NOT reduction_enabled) OR (lead_threshold_percent IS NOT NULL))),
    CONSTRAINT event_version_dynamic_balance_lead_threshold_percent_check CHECK (((lead_threshold_percent >= 0) AND (lead_threshold_percent <= 1000000000))),
    CONSTRAINT event_version_dynamic_balance_reduction_faces_check CHECK (((reduction_faces >= 1) AND (reduction_faces <= 6)))
);


--
-- Name: event_version_game_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_game_settings (
    version_id uuid NOT NULL,
    initial_balance integer NOT NULL,
    auto_advance_enabled boolean DEFAULT false NOT NULL,
    auto_advance_delay integer DEFAULT 10 NOT NULL,
    CONSTRAINT event_version_game_settings_auto_advance_delay_check CHECK (((auto_advance_delay >= 3) AND (auto_advance_delay <= 120))),
    CONSTRAINT event_version_game_settings_initial_balance_check CHECK (((initial_balance >= 0) AND (initial_balance <= 1000000)))
);


--
-- Name: event_version_jeopardy_categories; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_jeopardy_categories (
    id uuid NOT NULL,
    stage_id uuid NOT NULL,
    "position" integer NOT NULL,
    title character varying(200) NOT NULL,
    CONSTRAINT event_version_jeopardy_categories_position_check CHECK (("position" >= 0)),
    CONSTRAINT event_version_jeopardy_categories_title_check CHECK ((btrim((title)::text) <> ''::text))
);


--
-- Name: event_version_jeopardy_questions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_jeopardy_questions (
    stage_id uuid NOT NULL,
    category_id uuid NOT NULL,
    question_id uuid NOT NULL,
    points integer NOT NULL,
    CONSTRAINT event_version_jeopardy_questions_points_check CHECK (((points >= 1) AND (points <= 1000000)))
);


--
-- Name: event_version_jeopardy_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_jeopardy_settings (
    stage_id uuid NOT NULL,
    wrong_penalty integer,
    answer_mode text DEFAULT 'MANUAL'::text NOT NULL,
    manual_bonus_percent integer DEFAULT 100 NOT NULL,
    selection_mode text DEFAULT 'HOST'::text NOT NULL,
    vote_close_mode text DEFAULT 'ALL'::text NOT NULL,
    CONSTRAINT event_version_jeopardy_settings_answer_mode_check CHECK ((answer_mode = ANY (ARRAY['MANUAL'::text, 'CHOICE'::text]))),
    CONSTRAINT event_version_jeopardy_settings_manual_bonus_percent_check CHECK (((manual_bonus_percent >= 100) AND (manual_bonus_percent <= 1000))),
    CONSTRAINT event_version_jeopardy_settings_selection_mode_check CHECK ((selection_mode = ANY (ARRAY['HOST'::text, 'VOTE'::text, 'ROUND_ROBIN'::text]))),
    CONSTRAINT event_version_jeopardy_settings_vote_close_mode_check CHECK ((vote_close_mode = ANY (ARRAY['ALL'::text, 'HOST'::text]))),
    CONSTRAINT event_version_jeopardy_settings_wrong_penalty_check CHECK (((wrong_penalty >= 0) AND (wrong_penalty <= 1000000)))
);


--
-- Name: event_version_market_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_market_settings (
    stage_id uuid NOT NULL,
    question character varying(500) NOT NULL,
    outcome_a character varying(200) NOT NULL,
    outcome_b character varying(200) NOT NULL,
    min_bet integer NOT NULL,
    max_bet integer NOT NULL,
    allow_change boolean NOT NULL,
    show_pool boolean NOT NULL,
    no_winners text NOT NULL,
    no_winners_amount integer NOT NULL,
    no_bets text NOT NULL,
    no_bets_amount integer NOT NULL,
    image_id uuid,
    preset_outcome smallint,
    video_id uuid,
    CONSTRAINT event_version_market_settings_check CHECK (((max_bet >= min_bet) AND (max_bet <= 1000000))),
    CONSTRAINT event_version_market_settings_min_bet_check CHECK (((min_bet >= 0) AND (min_bet <= 1000000))),
    CONSTRAINT event_version_market_settings_no_bets_amount_check CHECK (((no_bets_amount >= 0) AND (no_bets_amount <= 1000000))),
    CONSTRAINT event_version_market_settings_no_bets_check CHECK ((no_bets = ANY (ARRAY['NONE'::text, 'REWARD'::text, 'PENALTY'::text]))),
    CONSTRAINT event_version_market_settings_no_winners_amount_check CHECK (((no_winners_amount >= 0) AND (no_winners_amount <= 1000000))),
    CONSTRAINT event_version_market_settings_no_winners_check CHECK ((no_winners = ANY (ARRAY['NONE'::text, 'RETURN'::text, 'REWARD'::text, 'PENALTY'::text]))),
    CONSTRAINT event_version_market_settings_preset_outcome_check CHECK ((preset_outcome = ANY (ARRAY[0, 1])))
);


--
-- Name: event_version_options; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_options (
    question_id uuid NOT NULL,
    "position" integer NOT NULL,
    text text NOT NULL,
    correct boolean NOT NULL,
    CONSTRAINT event_version_options_position_check CHECK (("position" >= 0))
);


--
-- Name: event_version_questions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_questions (
    id uuid NOT NULL,
    stage_id uuid NOT NULL,
    "position" integer NOT NULL,
    question jsonb NOT NULL,
    answer jsonb NOT NULL,
    image_id uuid,
    source_deck_id character varying(24),
    answer_rule text DEFAULT 'ANY'::text NOT NULL,
    CONSTRAINT event_version_questions_answer_rule_check CHECK ((answer_rule = ANY (ARRAY['ANY'::text, 'ALL'::text]))),
    CONSTRAINT event_version_questions_position_check CHECK (("position" >= 0))
);


--
-- Name: event_version_quiz_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_quiz_settings (
    stage_id uuid NOT NULL,
    speed_bonus integer NOT NULL,
    wrong_penalty integer NOT NULL,
    CONSTRAINT event_version_quiz_settings_speed_bonus_check CHECK (((speed_bonus >= 0) AND (speed_bonus <= 1000000))),
    CONSTRAINT event_version_quiz_settings_wrong_penalty_check CHECK (((wrong_penalty >= 0) AND (wrong_penalty <= 1000000)))
);


--
-- Name: event_version_rank_modifiers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_rank_modifiers (
    version_id uuid NOT NULL,
    "position" smallint NOT NULL,
    leader_penalty integer NOT NULL,
    trailing_bonus integer NOT NULL,
    CONSTRAINT event_version_rank_modifiers_leader_penalty_check CHECK (((leader_penalty >= 0) AND (leader_penalty <= 100))),
    CONSTRAINT event_version_rank_modifiers_position_check CHECK ((("position" >= 1) AND ("position" <= 3))),
    CONSTRAINT event_version_rank_modifiers_trailing_bonus_check CHECK (((trailing_bonus >= 0) AND (trailing_bonus <= 100)))
);


--
-- Name: event_version_roulette_multipliers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_roulette_multipliers (
    stage_id uuid NOT NULL,
    kind text NOT NULL,
    multiplier numeric(8,2) NOT NULL,
    CONSTRAINT event_version_roulette_multipliers_kind_check CHECK ((kind = ANY (ARRAY['NUMBER'::text, 'RED'::text, 'BLACK'::text, 'EVEN'::text, 'ODD'::text]))),
    CONSTRAINT event_version_roulette_multipliers_multiplier_check CHECK (((multiplier >= (0)::numeric) AND (multiplier <= (1000)::numeric)))
);


--
-- Name: event_version_roulette_sectors; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_roulette_sectors (
    stage_id uuid NOT NULL,
    number integer NOT NULL,
    weight integer NOT NULL,
    CONSTRAINT event_version_roulette_sectors_number_check CHECK (((number >= 0) AND (number <= 36))),
    CONSTRAINT event_version_roulette_sectors_weight_check CHECK (((weight >= 0) AND (weight <= 1000000)))
);


--
-- Name: event_version_roulette_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_roulette_settings (
    stage_id uuid NOT NULL,
    min_bet bigint NOT NULL,
    max_bet bigint NOT NULL,
    CONSTRAINT event_version_roulette_settings_check CHECK (((max_bet >= min_bet) AND (max_bet <= 1000000))),
    CONSTRAINT event_version_roulette_settings_min_bet_check CHECK (((min_bet >= 1) AND (min_bet <= 1000000)))
);


--
-- Name: event_version_stages; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_version_stages (
    id uuid NOT NULL,
    version_id uuid NOT NULL,
    "position" integer NOT NULL,
    title character varying(200) NOT NULL,
    type text NOT NULL,
    seconds integer DEFAULT 30 NOT NULL,
    points integer DEFAULT 100 NOT NULL,
    CONSTRAINT event_version_stages_points_check CHECK ((points >= 0)),
    CONSTRAINT event_version_stages_position_check CHECK (("position" >= 0)),
    CONSTRAINT event_version_stages_seconds_check CHECK ((seconds > 0)),
    CONSTRAINT event_version_stages_type_check CHECK ((type = ANY (ARRAY['QUIZ'::text, 'MARKET'::text, 'JEOPARDY'::text, 'AUCTION'::text, 'ROULETTE'::text, 'CASE'::text])))
);


--
-- Name: event_versions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE event_versions (
    id uuid NOT NULL,
    event_id uuid NOT NULL,
    revision bigint NOT NULL,
    title character varying(200) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    CONSTRAINT event_versions_revision_check CHECK ((revision > 0))
);


--
-- Name: events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE events (
    id uuid NOT NULL,
    owner_id bigint NOT NULL,
    title character varying(200) NOT NULL,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    published_version_id uuid,
    published_revision bigint,
    CONSTRAINT events_check CHECK (((published_version_id IS NULL) = (published_revision IS NULL))),
    CONSTRAINT events_check1 CHECK ((published_revision <= revision)),
    CONSTRAINT events_revision_check CHECK ((revision > 0))
);


--
-- Name: game_auction_bids; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_auction_bids (
    id uuid NOT NULL,
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    amount bigint NOT NULL,
    accepted_at timestamp with time zone DEFAULT clock_timestamp() NOT NULL,
    CONSTRAINT game_auction_bids_amount_check CHECK ((amount >= 0))
);


--
-- Name: game_auction_rounds; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_auction_rounds (
    round_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    lot_id uuid NOT NULL,
    winner_id uuid,
    winning_bid bigint,
    CONSTRAINT game_auction_rounds_check CHECK (((winner_id IS NULL) = (winning_bid IS NULL)))
);


--
-- Name: game_case_results; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_case_results (
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    sector_id uuid NOT NULL,
    percent integer,
    base_amount bigint NOT NULL,
    amount bigint NOT NULL
);


--
-- Name: game_jeopardy_answers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_jeopardy_answers (
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    option_position integer,
    correct boolean NOT NULL,
    option_positions integer[]
);


--
-- Name: game_jeopardy_presses; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_jeopardy_presses (
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    "position" smallint NOT NULL,
    received_at timestamp with time zone NOT NULL,
    CONSTRAINT game_jeopardy_presses_position_check CHECK ((("position" >= 1) AND ("position" <= 30)))
);


--
-- Name: game_jeopardy_selectors; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_jeopardy_selectors (
    round_id uuid NOT NULL,
    player_id uuid NOT NULL
);


--
-- Name: game_jeopardy_votes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_jeopardy_votes (
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    question_id uuid NOT NULL
);


--
-- Name: game_leader_draws; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_leader_draws (
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    face integer NOT NULL,
    applied boolean NOT NULL,
    balance_before bigint NOT NULL,
    balance_after bigint NOT NULL,
    CONSTRAINT game_leader_draws_face_check CHECK (((face >= 1) AND (face <= 6)))
);


--
-- Name: game_manual_adjustments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_manual_adjustments (
    id uuid NOT NULL,
    session_id uuid NOT NULL,
    player_id uuid NOT NULL,
    author_id bigint NOT NULL,
    amount bigint NOT NULL,
    reason character varying(500) NOT NULL,
    created_at timestamp with time zone DEFAULT clock_timestamp() NOT NULL,
    CONSTRAINT game_manual_adjustments_amount_check CHECK ((amount <> 0)),
    CONSTRAINT game_manual_adjustments_reason_check CHECK ((btrim((reason)::text) <> ''::text))
);


--
-- Name: game_market_bets; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_market_bets (
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    outcome smallint NOT NULL,
    amount bigint NOT NULL,
    revision bigint NOT NULL,
    CONSTRAINT game_market_bets_amount_check CHECK ((amount >= 0)),
    CONSTRAINT game_market_bets_outcome_check CHECK ((outcome = ANY (ARRAY[0, 1]))),
    CONSTRAINT game_market_bets_revision_check CHECK ((revision > 0))
);


--
-- Name: game_market_reveals; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_market_reveals (
    round_id uuid NOT NULL,
    started_at timestamp with time zone DEFAULT clock_timestamp() NOT NULL
);


--
-- Name: game_quiz_answers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_quiz_answers (
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    option_position integer NOT NULL,
    received_at timestamp with time zone NOT NULL,
    option_positions integer[],
    correct boolean
);


--
-- Name: game_roulette_bets; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_roulette_bets (
    id uuid NOT NULL,
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    kind text NOT NULL,
    number integer,
    amount bigint NOT NULL,
    CONSTRAINT game_roulette_bets_amount_check CHECK ((amount > 0)),
    CONSTRAINT game_roulette_bets_check CHECK ((((kind = 'NUMBER'::text) AND (number IS NOT NULL) AND ((number >= 0) AND (number <= 36))) OR ((kind = ANY (ARRAY['RED'::text, 'BLACK'::text, 'EVEN'::text, 'ODD'::text])) AND (number IS NULL))))
);


--
-- Name: game_round_rank_snapshot; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_round_rank_snapshot (
    round_id uuid NOT NULL,
    player_id uuid NOT NULL,
    leader_rank integer NOT NULL,
    trailing_rank integer NOT NULL,
    CONSTRAINT game_round_rank_snapshot_leader_rank_check CHECK ((leader_rank > 0)),
    CONSTRAINT game_round_rank_snapshot_trailing_rank_check CHECK ((trailing_rank > 0))
);


--
-- Name: game_rounds; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_rounds (
    id uuid NOT NULL,
    session_id uuid NOT NULL,
    stage_id uuid NOT NULL,
    question_id uuid,
    sequence_no integer NOT NULL,
    phase text NOT NULL,
    opened_at timestamp with time zone NOT NULL,
    deadline timestamp with time zone,
    result integer,
    result_at timestamp with time zone,
    CONSTRAINT game_rounds_phase_check CHECK ((phase = ANY (ARRAY['BOARD'::text, 'PREPARING'::text, 'OPEN'::text, 'AWAIT_RESULT'::text, 'RESULT'::text]))),
    CONSTRAINT game_rounds_result_check CHECK (((result >= 0) AND (result <= 36))),
    CONSTRAINT game_rounds_sequence_no_check CHECK ((sequence_no >= 0))
);


--
-- Name: game_score_entries; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_score_entries (
    session_id uuid NOT NULL,
    player_id uuid NOT NULL,
    round_id uuid,
    kind text NOT NULL,
    amount bigint NOT NULL,
    CONSTRAINT game_score_entries_kind_check CHECK ((kind = ANY (ARRAY['INITIAL'::text, 'QUIZ'::text, 'MARKET'::text, 'MANUAL'::text, 'JEOPARDY'::text, 'LEADER_DRAW'::text, 'AUCTION'::text, 'ROULETTE'::text, 'CASE'::text]))),
    CONSTRAINT game_score_entries_round_check CHECK ((((kind = 'INITIAL'::text) AND (round_id IS NULL)) OR ((kind = ANY (ARRAY['QUIZ'::text, 'MARKET'::text, 'JEOPARDY'::text, 'LEADER_DRAW'::text, 'AUCTION'::text, 'ROULETTE'::text, 'CASE'::text])) AND (round_id IS NOT NULL)) OR (kind = 'MANUAL'::text)))
);


--
-- Name: game_sessions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE game_sessions (
    id uuid NOT NULL,
    event_id uuid NOT NULL,
    event_version_id uuid NOT NULL,
    event_revision bigint NOT NULL,
    join_code character varying(6) NOT NULL,
    invite_id uuid NOT NULL,
    status text NOT NULL,
    created_at timestamp with time zone NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    auto_advance_seconds integer,
    auto_advance_delay integer DEFAULT 10 NOT NULL,
    CONSTRAINT game_sessions_auto_advance_delay_check CHECK (((auto_advance_delay >= 3) AND (auto_advance_delay <= 120))),
    CONSTRAINT game_sessions_auto_advance_seconds_check CHECK (((auto_advance_seconds >= 3) AND (auto_advance_seconds <= 120))),
    CONSTRAINT game_sessions_check CHECK ((expires_at > created_at)),
    CONSTRAINT game_sessions_join_code_check CHECK (((join_code)::text ~ '^[0-9]{6}$'::text)),
    CONSTRAINT game_sessions_status_check CHECK ((status = ANY (ARRAY['LOBBY'::text, 'EXPIRED'::text, 'CLOSED'::text, 'RUNNING'::text, 'FINISHED'::text])))
);


--
-- Name: market_video_assets; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE market_video_assets (
    id uuid NOT NULL,
    event_id uuid NOT NULL,
    duration_ms integer NOT NULL,
    size_bytes bigint NOT NULL,
    CONSTRAINT market_video_assets_duration_ms_check CHECK (((duration_ms >= 1) AND (duration_ms <= 300000))),
    CONSTRAINT market_video_assets_size_bytes_check CHECK (((size_bytes >= 1) AND (size_bytes <= 52428800)))
);


--
-- Name: session_players; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE session_players (
    id uuid NOT NULL,
    session_id uuid NOT NULL,
    name character varying(80) NOT NULL,
    seat smallint NOT NULL,
    token_hash bytea NOT NULL,
    join_request_id uuid NOT NULL,
    kicked_at timestamp with time zone,
    left_at timestamp with time zone,
    user_id bigint,
    CONSTRAINT session_players_name_check CHECK ((btrim((name)::text) <> ''::text)),
    CONSTRAINT session_players_seat_check CHECK (((seat >= 1) AND (seat <= 30))),
    CONSTRAINT session_players_token_hash_check CHECK ((octet_length(token_hash) = 32))
);


--
-- Name: users; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE users (
    id bigint NOT NULL,
    email character varying(255) NOT NULL,
    password_hash character varying(255),
    role character varying(255) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    username character varying(100) NOT NULL,
    description character varying(2000) DEFAULT ''::character varying NOT NULL,
    CONSTRAINT users_role_check CHECK (((role)::text = ANY (ARRAY[('USER'::character varying)::text, ('ADMIN'::character varying)::text])))
);


--
-- Name: users_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE users ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME users_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: demo_installation demo_installation_event_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY demo_installation
    ADD CONSTRAINT demo_installation_event_id_key UNIQUE (event_id);


--
-- Name: demo_installation demo_installation_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY demo_installation
    ADD CONSTRAINT demo_installation_pkey PRIMARY KEY (name);


--
-- Name: demo_installation demo_installation_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY demo_installation
    ADD CONSTRAINT demo_installation_user_id_key UNIQUE (user_id);


--
-- Name: event_draft_auction_lots event_draft_auction_lots_event_id_stage_id_position_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_auction_lots
    ADD CONSTRAINT event_draft_auction_lots_event_id_stage_id_position_key UNIQUE (event_id, stage_id, "position");


--
-- Name: event_draft_auction_lots event_draft_auction_lots_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_auction_lots
    ADD CONSTRAINT event_draft_auction_lots_pkey PRIMARY KEY (event_id, stage_id, id);


--
-- Name: event_draft_auction_settings event_draft_auction_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_auction_settings
    ADD CONSTRAINT event_draft_auction_settings_pkey PRIMARY KEY (event_id, stage_id);


--
-- Name: event_draft_case_sectors event_draft_case_sectors_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_case_sectors
    ADD CONSTRAINT event_draft_case_sectors_pkey PRIMARY KEY (event_id, stage_id, id);


--
-- Name: event_draft_case_settings event_draft_case_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_case_settings
    ADD CONSTRAINT event_draft_case_settings_pkey PRIMARY KEY (event_id, stage_id);


--
-- Name: event_draft_jeopardy_categories event_draft_jeopardy_categories_event_id_stage_id_position_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_jeopardy_categories
    ADD CONSTRAINT event_draft_jeopardy_categories_event_id_stage_id_position_key UNIQUE (event_id, stage_id, "position");


--
-- Name: event_draft_jeopardy_categories event_draft_jeopardy_categories_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_jeopardy_categories
    ADD CONSTRAINT event_draft_jeopardy_categories_pkey PRIMARY KEY (event_id, stage_id, id);


--
-- Name: event_draft_jeopardy_prices event_draft_jeopardy_prices_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_jeopardy_prices
    ADD CONSTRAINT event_draft_jeopardy_prices_pkey PRIMARY KEY (event_id, stage_id, category_id, source_card_id);


--
-- Name: event_draft_jeopardy_settings event_draft_jeopardy_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_jeopardy_settings
    ADD CONSTRAINT event_draft_jeopardy_settings_pkey PRIMARY KEY (event_id, stage_id);


--
-- Name: event_draft_market_settings event_draft_market_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_market_settings
    ADD CONSTRAINT event_draft_market_settings_pkey PRIMARY KEY (event_id, stage_id);


--
-- Name: event_draft_quiz_settings event_draft_quiz_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_quiz_settings
    ADD CONSTRAINT event_draft_quiz_settings_pkey PRIMARY KEY (event_id, stage_id);


--
-- Name: event_draft_roulette_multipliers event_draft_roulette_multipliers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_roulette_multipliers
    ADD CONSTRAINT event_draft_roulette_multipliers_pkey PRIMARY KEY (event_id, stage_id, kind);


--
-- Name: event_draft_roulette_sectors event_draft_roulette_sectors_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_roulette_sectors
    ADD CONSTRAINT event_draft_roulette_sectors_pkey PRIMARY KEY (event_id, stage_id, number);


--
-- Name: event_draft_roulette_settings event_draft_roulette_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_roulette_settings
    ADD CONSTRAINT event_draft_roulette_settings_pkey PRIMARY KEY (event_id, stage_id);


--
-- Name: event_draft_stages event_draft_stages_event_id_position_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_stages
    ADD CONSTRAINT event_draft_stages_event_id_position_key UNIQUE (event_id, "position");


--
-- Name: event_draft_stages event_draft_stages_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_stages
    ADD CONSTRAINT event_draft_stages_pkey PRIMARY KEY (event_id, id);


--
-- Name: event_dynamic_balance event_dynamic_balance_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_dynamic_balance
    ADD CONSTRAINT event_dynamic_balance_pkey PRIMARY KEY (event_id);


--
-- Name: event_game_settings event_game_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_game_settings
    ADD CONSTRAINT event_game_settings_pkey PRIMARY KEY (event_id);


--
-- Name: event_rank_modifiers event_rank_modifiers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_rank_modifiers
    ADD CONSTRAINT event_rank_modifiers_pkey PRIMARY KEY (event_id, "position");


--
-- Name: event_version_auction_lots event_version_auction_lots_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_auction_lots
    ADD CONSTRAINT event_version_auction_lots_pkey PRIMARY KEY (id);


--
-- Name: event_version_auction_lots event_version_auction_lots_stage_id_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_auction_lots
    ADD CONSTRAINT event_version_auction_lots_stage_id_id_key UNIQUE (stage_id, id);


--
-- Name: event_version_auction_lots event_version_auction_lots_stage_id_position_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_auction_lots
    ADD CONSTRAINT event_version_auction_lots_stage_id_position_key UNIQUE (stage_id, "position");


--
-- Name: event_version_auction_settings event_version_auction_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_auction_settings
    ADD CONSTRAINT event_version_auction_settings_pkey PRIMARY KEY (stage_id);


--
-- Name: event_version_case_sectors event_version_case_sectors_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_case_sectors
    ADD CONSTRAINT event_version_case_sectors_pkey PRIMARY KEY (id);


--
-- Name: event_version_case_sectors event_version_case_sectors_stage_id_position_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_case_sectors
    ADD CONSTRAINT event_version_case_sectors_stage_id_position_key UNIQUE (stage_id, "position");


--
-- Name: event_version_case_settings event_version_case_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_case_settings
    ADD CONSTRAINT event_version_case_settings_pkey PRIMARY KEY (stage_id);


--
-- Name: event_version_dynamic_balance event_version_dynamic_balance_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_dynamic_balance
    ADD CONSTRAINT event_version_dynamic_balance_pkey PRIMARY KEY (version_id);


--
-- Name: event_version_game_settings event_version_game_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_game_settings
    ADD CONSTRAINT event_version_game_settings_pkey PRIMARY KEY (version_id);


--
-- Name: event_version_jeopardy_categories event_version_jeopardy_categories_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_jeopardy_categories
    ADD CONSTRAINT event_version_jeopardy_categories_pkey PRIMARY KEY (id);


--
-- Name: event_version_jeopardy_categories event_version_jeopardy_categories_stage_id_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_jeopardy_categories
    ADD CONSTRAINT event_version_jeopardy_categories_stage_id_id_key UNIQUE (stage_id, id);


--
-- Name: event_version_jeopardy_categories event_version_jeopardy_categories_stage_id_position_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_jeopardy_categories
    ADD CONSTRAINT event_version_jeopardy_categories_stage_id_position_key UNIQUE (stage_id, "position");


--
-- Name: event_version_jeopardy_questions event_version_jeopardy_questions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_jeopardy_questions
    ADD CONSTRAINT event_version_jeopardy_questions_pkey PRIMARY KEY (question_id);


--
-- Name: event_version_jeopardy_settings event_version_jeopardy_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_jeopardy_settings
    ADD CONSTRAINT event_version_jeopardy_settings_pkey PRIMARY KEY (stage_id);


--
-- Name: event_version_market_settings event_version_market_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_market_settings
    ADD CONSTRAINT event_version_market_settings_pkey PRIMARY KEY (stage_id);


--
-- Name: event_version_options event_version_options_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_options
    ADD CONSTRAINT event_version_options_pkey PRIMARY KEY (question_id, "position");


--
-- Name: event_version_questions event_version_questions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_questions
    ADD CONSTRAINT event_version_questions_pkey PRIMARY KEY (id);


--
-- Name: event_version_questions event_version_questions_stage_id_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_questions
    ADD CONSTRAINT event_version_questions_stage_id_id_key UNIQUE (stage_id, id);


--
-- Name: event_version_questions event_version_questions_stage_id_position_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_questions
    ADD CONSTRAINT event_version_questions_stage_id_position_key UNIQUE (stage_id, "position");


--
-- Name: event_version_quiz_settings event_version_quiz_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_quiz_settings
    ADD CONSTRAINT event_version_quiz_settings_pkey PRIMARY KEY (stage_id);


--
-- Name: event_version_rank_modifiers event_version_rank_modifiers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_rank_modifiers
    ADD CONSTRAINT event_version_rank_modifiers_pkey PRIMARY KEY (version_id, "position");


--
-- Name: event_version_roulette_multipliers event_version_roulette_multipliers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_roulette_multipliers
    ADD CONSTRAINT event_version_roulette_multipliers_pkey PRIMARY KEY (stage_id, kind);


--
-- Name: event_version_roulette_sectors event_version_roulette_sectors_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_roulette_sectors
    ADD CONSTRAINT event_version_roulette_sectors_pkey PRIMARY KEY (stage_id, number);


--
-- Name: event_version_roulette_settings event_version_roulette_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_roulette_settings
    ADD CONSTRAINT event_version_roulette_settings_pkey PRIMARY KEY (stage_id);


--
-- Name: event_version_stages event_version_stages_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_stages
    ADD CONSTRAINT event_version_stages_pkey PRIMARY KEY (id);


--
-- Name: event_version_stages event_version_stages_version_id_position_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_stages
    ADD CONSTRAINT event_version_stages_version_id_position_key UNIQUE (version_id, "position");


--
-- Name: event_versions event_versions_event_id_id_revision_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_versions
    ADD CONSTRAINT event_versions_event_id_id_revision_key UNIQUE (event_id, id, revision);


--
-- Name: event_versions event_versions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_versions
    ADD CONSTRAINT event_versions_pkey PRIMARY KEY (id);


--
-- Name: events events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY events
    ADD CONSTRAINT events_pkey PRIMARY KEY (id);


--
-- Name: game_auction_bids game_auction_bids_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_auction_bids
    ADD CONSTRAINT game_auction_bids_pkey PRIMARY KEY (id);


--
-- Name: game_auction_rounds game_auction_rounds_lot_unique; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_auction_rounds
    ADD CONSTRAINT game_auction_rounds_lot_unique UNIQUE (stage_id, lot_id);


--
-- Name: game_auction_rounds game_auction_rounds_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_auction_rounds
    ADD CONSTRAINT game_auction_rounds_pkey PRIMARY KEY (round_id);


--
-- Name: game_case_results game_case_results_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_case_results
    ADD CONSTRAINT game_case_results_pkey PRIMARY KEY (round_id, player_id);


--
-- Name: game_jeopardy_answers game_jeopardy_answers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_answers
    ADD CONSTRAINT game_jeopardy_answers_pkey PRIMARY KEY (round_id, player_id);


--
-- Name: game_jeopardy_presses game_jeopardy_presses_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_presses
    ADD CONSTRAINT game_jeopardy_presses_pkey PRIMARY KEY (round_id, player_id);


--
-- Name: game_jeopardy_presses game_jeopardy_presses_round_id_position_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_presses
    ADD CONSTRAINT game_jeopardy_presses_round_id_position_key UNIQUE (round_id, "position");


--
-- Name: game_jeopardy_selectors game_jeopardy_selectors_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_selectors
    ADD CONSTRAINT game_jeopardy_selectors_pkey PRIMARY KEY (round_id);


--
-- Name: game_jeopardy_votes game_jeopardy_votes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_votes
    ADD CONSTRAINT game_jeopardy_votes_pkey PRIMARY KEY (round_id, player_id);


--
-- Name: game_leader_draws game_leader_draws_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_leader_draws
    ADD CONSTRAINT game_leader_draws_pkey PRIMARY KEY (round_id);


--
-- Name: game_manual_adjustments game_manual_adjustments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_manual_adjustments
    ADD CONSTRAINT game_manual_adjustments_pkey PRIMARY KEY (id);


--
-- Name: game_market_bets game_market_bets_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_market_bets
    ADD CONSTRAINT game_market_bets_pkey PRIMARY KEY (round_id, player_id, outcome);


--
-- Name: game_market_reveals game_market_reveals_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_market_reveals
    ADD CONSTRAINT game_market_reveals_pkey PRIMARY KEY (round_id);


--
-- Name: game_quiz_answers game_quiz_answers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_quiz_answers
    ADD CONSTRAINT game_quiz_answers_pkey PRIMARY KEY (round_id, player_id);


--
-- Name: game_roulette_bets game_roulette_bets_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_roulette_bets
    ADD CONSTRAINT game_roulette_bets_pkey PRIMARY KEY (id);


--
-- Name: game_round_rank_snapshot game_round_rank_snapshot_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_round_rank_snapshot
    ADD CONSTRAINT game_round_rank_snapshot_pkey PRIMARY KEY (round_id, player_id);


--
-- Name: game_rounds game_rounds_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_rounds
    ADD CONSTRAINT game_rounds_pkey PRIMARY KEY (id);


--
-- Name: game_rounds game_rounds_session_id_sequence_no_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_rounds
    ADD CONSTRAINT game_rounds_session_id_sequence_no_key UNIQUE (session_id, sequence_no);


--
-- Name: game_sessions game_sessions_invite_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_sessions
    ADD CONSTRAINT game_sessions_invite_id_key UNIQUE (invite_id);


--
-- Name: game_sessions game_sessions_join_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_sessions
    ADD CONSTRAINT game_sessions_join_code_key UNIQUE (join_code);


--
-- Name: game_sessions game_sessions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_sessions
    ADD CONSTRAINT game_sessions_pkey PRIMARY KEY (id);


--
-- Name: market_video_assets market_video_assets_event_id_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY market_video_assets
    ADD CONSTRAINT market_video_assets_event_id_id_key UNIQUE (event_id, id);


--
-- Name: market_video_assets market_video_assets_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY market_video_assets
    ADD CONSTRAINT market_video_assets_pkey PRIMARY KEY (id);


--
-- Name: session_players session_players_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY session_players
    ADD CONSTRAINT session_players_pkey PRIMARY KEY (id);


--
-- Name: session_players session_players_session_id_join_request_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY session_players
    ADD CONSTRAINT session_players_session_id_join_request_id_key UNIQUE (session_id, join_request_id);


--
-- Name: session_players session_players_session_id_token_hash_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY session_players
    ADD CONSTRAINT session_players_session_id_token_hash_key UNIQUE (session_id, token_hash);


--
-- Name: users users_email_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY users
    ADD CONSTRAINT users_email_key UNIQUE (email);


--
-- Name: users users_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);


--
-- Name: events_owner_updated_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX events_owner_updated_idx ON events USING btree (owner_id, updated_at DESC, id);


--
-- Name: game_auction_bids_round_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX game_auction_bids_round_idx ON game_auction_bids USING btree (round_id, amount DESC);


--
-- Name: game_manual_adjustments_session_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX game_manual_adjustments_session_idx ON game_manual_adjustments USING btree (session_id, created_at, id);


--
-- Name: game_roulette_bets_round_player; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX game_roulette_bets_round_player ON game_roulette_bets USING btree (round_id, player_id);


--
-- Name: game_rounds_open_deadline; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX game_rounds_open_deadline ON game_rounds USING btree (deadline, session_id) WHERE (phase = 'OPEN'::text);


--
-- Name: game_rounds_preparing_opened; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX game_rounds_preparing_opened ON game_rounds USING btree (opened_at, session_id) WHERE (phase = 'PREPARING'::text);


--
-- Name: game_score_entries_session_player_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX game_score_entries_session_player_idx ON game_score_entries USING btree (session_id, player_id);


--
-- Name: game_score_initial_once; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX game_score_initial_once ON game_score_entries USING btree (session_id, player_id) WHERE (kind = 'INITIAL'::text);


--
-- Name: game_score_jeopardy_once; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX game_score_jeopardy_once ON game_score_entries USING btree (round_id, player_id) WHERE (kind = 'JEOPARDY'::text);


--
-- Name: game_score_leader_draw_once; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX game_score_leader_draw_once ON game_score_entries USING btree (round_id) WHERE (kind = 'LEADER_DRAW'::text);


--
-- Name: game_score_roulette_once; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX game_score_roulette_once ON game_score_entries USING btree (round_id, player_id) WHERE (kind = 'ROULETTE'::text);


--
-- Name: game_score_round_once; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX game_score_round_once ON game_score_entries USING btree (round_id, player_id, kind) WHERE (kind = ANY (ARRAY['QUIZ'::text, 'MARKET'::text]));


--
-- Name: game_sessions_event_version_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX game_sessions_event_version_idx ON game_sessions USING btree (event_id, event_version_id);


--
-- Name: game_sessions_open_version_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX game_sessions_open_version_idx ON game_sessions USING btree (event_version_id) WHERE (status = 'LOBBY'::text);


--
-- Name: session_players_active_seat_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX session_players_active_seat_idx ON session_players USING btree (session_id, seat) WHERE ((kicked_at IS NULL) AND (left_at IS NULL));


--
-- Name: session_players_session_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX session_players_session_user_idx ON session_players USING btree (session_id, user_id) WHERE (user_id IS NOT NULL);


--
-- Name: demo_installation demo_installation_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY demo_installation
    ADD CONSTRAINT demo_installation_user_id_fkey FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE;


--
-- Name: event_draft_auction_lots event_draft_auction_lots_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_auction_lots
    ADD CONSTRAINT event_draft_auction_lots_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_auction_settings(event_id, stage_id) ON DELETE CASCADE;


--
-- Name: event_draft_auction_settings event_draft_auction_settings_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_auction_settings
    ADD CONSTRAINT event_draft_auction_settings_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE;


--
-- Name: event_draft_case_sectors event_draft_case_sectors_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_case_sectors
    ADD CONSTRAINT event_draft_case_sectors_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_case_settings(event_id, stage_id) ON DELETE CASCADE;


--
-- Name: event_draft_case_settings event_draft_case_settings_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_case_settings
    ADD CONSTRAINT event_draft_case_settings_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE;


--
-- Name: event_draft_jeopardy_categories event_draft_jeopardy_categories_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_jeopardy_categories
    ADD CONSTRAINT event_draft_jeopardy_categories_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE;


--
-- Name: event_draft_jeopardy_prices event_draft_jeopardy_prices_event_id_stage_id_category_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_jeopardy_prices
    ADD CONSTRAINT event_draft_jeopardy_prices_event_id_stage_id_category_id_fkey FOREIGN KEY (event_id, stage_id, category_id) REFERENCES event_draft_jeopardy_categories(event_id, stage_id, id) ON DELETE CASCADE;


--
-- Name: event_draft_jeopardy_settings event_draft_jeopardy_settings_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_jeopardy_settings
    ADD CONSTRAINT event_draft_jeopardy_settings_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE;


--
-- Name: event_draft_market_settings event_draft_market_settings_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_market_settings
    ADD CONSTRAINT event_draft_market_settings_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE;


--
-- Name: event_draft_market_settings event_draft_market_settings_event_id_video_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_market_settings
    ADD CONSTRAINT event_draft_market_settings_event_id_video_id_fkey FOREIGN KEY (event_id, video_id) REFERENCES market_video_assets(event_id, id);


--
-- Name: event_draft_quiz_settings event_draft_quiz_settings_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_quiz_settings
    ADD CONSTRAINT event_draft_quiz_settings_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE;


--
-- Name: event_draft_roulette_multipliers event_draft_roulette_multipliers_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_roulette_multipliers
    ADD CONSTRAINT event_draft_roulette_multipliers_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_roulette_settings(event_id, stage_id) ON DELETE CASCADE;


--
-- Name: event_draft_roulette_sectors event_draft_roulette_sectors_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_roulette_sectors
    ADD CONSTRAINT event_draft_roulette_sectors_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_roulette_settings(event_id, stage_id) ON DELETE CASCADE;


--
-- Name: event_draft_roulette_settings event_draft_roulette_settings_event_id_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_roulette_settings
    ADD CONSTRAINT event_draft_roulette_settings_event_id_stage_id_fkey FOREIGN KEY (event_id, stage_id) REFERENCES event_draft_stages(event_id, id) ON DELETE CASCADE;


--
-- Name: event_draft_stages event_draft_stages_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_draft_stages
    ADD CONSTRAINT event_draft_stages_event_id_fkey FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE;


--
-- Name: event_dynamic_balance event_dynamic_balance_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_dynamic_balance
    ADD CONSTRAINT event_dynamic_balance_event_id_fkey FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE;


--
-- Name: event_game_settings event_game_settings_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_game_settings
    ADD CONSTRAINT event_game_settings_event_id_fkey FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE;


--
-- Name: events event_published_version_fk; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY events
    ADD CONSTRAINT event_published_version_fk FOREIGN KEY (id, published_version_id, published_revision) REFERENCES event_versions(event_id, id, revision) DEFERRABLE INITIALLY DEFERRED;


--
-- Name: event_rank_modifiers event_rank_modifiers_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_rank_modifiers
    ADD CONSTRAINT event_rank_modifiers_event_id_fkey FOREIGN KEY (event_id) REFERENCES event_dynamic_balance(event_id) ON DELETE CASCADE;


--
-- Name: event_version_auction_lots event_version_auction_lots_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_auction_lots
    ADD CONSTRAINT event_version_auction_lots_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: event_version_auction_settings event_version_auction_settings_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_auction_settings
    ADD CONSTRAINT event_version_auction_settings_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: event_version_case_sectors event_version_case_sectors_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_case_sectors
    ADD CONSTRAINT event_version_case_sectors_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_case_settings(stage_id) ON DELETE CASCADE;


--
-- Name: event_version_case_settings event_version_case_settings_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_case_settings
    ADD CONSTRAINT event_version_case_settings_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: event_version_dynamic_balance event_version_dynamic_balance_version_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_dynamic_balance
    ADD CONSTRAINT event_version_dynamic_balance_version_id_fkey FOREIGN KEY (version_id) REFERENCES event_versions(id) ON DELETE CASCADE;


--
-- Name: event_version_game_settings event_version_game_settings_version_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_game_settings
    ADD CONSTRAINT event_version_game_settings_version_id_fkey FOREIGN KEY (version_id) REFERENCES event_versions(id) ON DELETE CASCADE;


--
-- Name: event_version_jeopardy_categories event_version_jeopardy_categories_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_jeopardy_categories
    ADD CONSTRAINT event_version_jeopardy_categories_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: event_version_jeopardy_questions event_version_jeopardy_questions_stage_id_category_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_jeopardy_questions
    ADD CONSTRAINT event_version_jeopardy_questions_stage_id_category_id_fkey FOREIGN KEY (stage_id, category_id) REFERENCES event_version_jeopardy_categories(stage_id, id) ON DELETE CASCADE;


--
-- Name: event_version_jeopardy_questions event_version_jeopardy_questions_stage_id_question_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_jeopardy_questions
    ADD CONSTRAINT event_version_jeopardy_questions_stage_id_question_id_fkey FOREIGN KEY (stage_id, question_id) REFERENCES event_version_questions(stage_id, id) ON DELETE CASCADE;


--
-- Name: event_version_jeopardy_settings event_version_jeopardy_settings_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_jeopardy_settings
    ADD CONSTRAINT event_version_jeopardy_settings_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: event_version_market_settings event_version_market_settings_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_market_settings
    ADD CONSTRAINT event_version_market_settings_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: event_version_market_settings event_version_market_settings_video_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_market_settings
    ADD CONSTRAINT event_version_market_settings_video_id_fkey FOREIGN KEY (video_id) REFERENCES market_video_assets(id);


--
-- Name: event_version_options event_version_options_question_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_options
    ADD CONSTRAINT event_version_options_question_id_fkey FOREIGN KEY (question_id) REFERENCES event_version_questions(id) ON DELETE CASCADE;


--
-- Name: event_version_questions event_version_questions_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_questions
    ADD CONSTRAINT event_version_questions_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: event_version_quiz_settings event_version_quiz_settings_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_quiz_settings
    ADD CONSTRAINT event_version_quiz_settings_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: event_version_rank_modifiers event_version_rank_modifiers_version_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_rank_modifiers
    ADD CONSTRAINT event_version_rank_modifiers_version_id_fkey FOREIGN KEY (version_id) REFERENCES event_version_dynamic_balance(version_id) ON DELETE CASCADE;


--
-- Name: event_version_roulette_multipliers event_version_roulette_multipliers_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_roulette_multipliers
    ADD CONSTRAINT event_version_roulette_multipliers_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_roulette_settings(stage_id) ON DELETE CASCADE;


--
-- Name: event_version_roulette_sectors event_version_roulette_sectors_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_roulette_sectors
    ADD CONSTRAINT event_version_roulette_sectors_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_roulette_settings(stage_id) ON DELETE CASCADE;


--
-- Name: event_version_roulette_settings event_version_roulette_settings_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_roulette_settings
    ADD CONSTRAINT event_version_roulette_settings_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: event_version_stages event_version_stages_version_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_version_stages
    ADD CONSTRAINT event_version_stages_version_id_fkey FOREIGN KEY (version_id) REFERENCES event_versions(id) ON DELETE CASCADE;


--
-- Name: event_versions event_versions_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY event_versions
    ADD CONSTRAINT event_versions_event_id_fkey FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE;


--
-- Name: events events_owner_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY events
    ADD CONSTRAINT events_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES users(id) ON DELETE CASCADE;


--
-- Name: game_auction_bids game_auction_bids_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_auction_bids
    ADD CONSTRAINT game_auction_bids_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_auction_bids game_auction_bids_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_auction_bids
    ADD CONSTRAINT game_auction_bids_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_auction_rounds(round_id) ON DELETE CASCADE;


--
-- Name: game_auction_rounds game_auction_rounds_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_auction_rounds
    ADD CONSTRAINT game_auction_rounds_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_auction_rounds game_auction_rounds_stage_id_lot_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_auction_rounds
    ADD CONSTRAINT game_auction_rounds_stage_id_lot_id_fkey FOREIGN KEY (stage_id, lot_id) REFERENCES event_version_auction_lots(stage_id, id) ON DELETE CASCADE;


--
-- Name: game_auction_rounds game_auction_rounds_winner_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_auction_rounds
    ADD CONSTRAINT game_auction_rounds_winner_id_fkey FOREIGN KEY (winner_id) REFERENCES session_players(id);


--
-- Name: game_case_results game_case_results_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_case_results
    ADD CONSTRAINT game_case_results_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_case_results game_case_results_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_case_results
    ADD CONSTRAINT game_case_results_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_case_results game_case_results_sector_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_case_results
    ADD CONSTRAINT game_case_results_sector_id_fkey FOREIGN KEY (sector_id) REFERENCES event_version_case_sectors(id) ON DELETE CASCADE;


--
-- Name: game_jeopardy_answers game_jeopardy_answers_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_answers
    ADD CONSTRAINT game_jeopardy_answers_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_jeopardy_answers game_jeopardy_answers_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_answers
    ADD CONSTRAINT game_jeopardy_answers_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_jeopardy_presses game_jeopardy_presses_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_presses
    ADD CONSTRAINT game_jeopardy_presses_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_jeopardy_presses game_jeopardy_presses_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_presses
    ADD CONSTRAINT game_jeopardy_presses_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_jeopardy_selectors game_jeopardy_selectors_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_selectors
    ADD CONSTRAINT game_jeopardy_selectors_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_jeopardy_selectors game_jeopardy_selectors_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_selectors
    ADD CONSTRAINT game_jeopardy_selectors_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_jeopardy_votes game_jeopardy_votes_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_votes
    ADD CONSTRAINT game_jeopardy_votes_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_jeopardy_votes game_jeopardy_votes_question_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_votes
    ADD CONSTRAINT game_jeopardy_votes_question_id_fkey FOREIGN KEY (question_id) REFERENCES event_version_questions(id) ON DELETE CASCADE;


--
-- Name: game_jeopardy_votes game_jeopardy_votes_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_jeopardy_votes
    ADD CONSTRAINT game_jeopardy_votes_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_leader_draws game_leader_draws_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_leader_draws
    ADD CONSTRAINT game_leader_draws_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_leader_draws game_leader_draws_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_leader_draws
    ADD CONSTRAINT game_leader_draws_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_manual_adjustments game_manual_adjustments_author_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_manual_adjustments
    ADD CONSTRAINT game_manual_adjustments_author_id_fkey FOREIGN KEY (author_id) REFERENCES users(id);


--
-- Name: game_manual_adjustments game_manual_adjustments_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_manual_adjustments
    ADD CONSTRAINT game_manual_adjustments_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_manual_adjustments game_manual_adjustments_session_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_manual_adjustments
    ADD CONSTRAINT game_manual_adjustments_session_id_fkey FOREIGN KEY (session_id) REFERENCES game_sessions(id) ON DELETE CASCADE;


--
-- Name: game_market_bets game_market_bets_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_market_bets
    ADD CONSTRAINT game_market_bets_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_market_bets game_market_bets_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_market_bets
    ADD CONSTRAINT game_market_bets_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_market_reveals game_market_reveals_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_market_reveals
    ADD CONSTRAINT game_market_reveals_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_quiz_answers game_quiz_answers_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_quiz_answers
    ADD CONSTRAINT game_quiz_answers_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_quiz_answers game_quiz_answers_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_quiz_answers
    ADD CONSTRAINT game_quiz_answers_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_roulette_bets game_roulette_bets_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_roulette_bets
    ADD CONSTRAINT game_roulette_bets_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_roulette_bets game_roulette_bets_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_roulette_bets
    ADD CONSTRAINT game_roulette_bets_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_round_rank_snapshot game_round_rank_snapshot_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_round_rank_snapshot
    ADD CONSTRAINT game_round_rank_snapshot_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_round_rank_snapshot game_round_rank_snapshot_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_round_rank_snapshot
    ADD CONSTRAINT game_round_rank_snapshot_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_rounds game_rounds_question_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_rounds
    ADD CONSTRAINT game_rounds_question_id_fkey FOREIGN KEY (question_id) REFERENCES event_version_questions(id) ON DELETE CASCADE;


--
-- Name: game_rounds game_rounds_session_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_rounds
    ADD CONSTRAINT game_rounds_session_id_fkey FOREIGN KEY (session_id) REFERENCES game_sessions(id) ON DELETE CASCADE;


--
-- Name: game_rounds game_rounds_stage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_rounds
    ADD CONSTRAINT game_rounds_stage_id_fkey FOREIGN KEY (stage_id) REFERENCES event_version_stages(id) ON DELETE CASCADE;


--
-- Name: game_score_entries game_score_entries_player_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_score_entries
    ADD CONSTRAINT game_score_entries_player_id_fkey FOREIGN KEY (player_id) REFERENCES session_players(id);


--
-- Name: game_score_entries game_score_entries_round_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_score_entries
    ADD CONSTRAINT game_score_entries_round_id_fkey FOREIGN KEY (round_id) REFERENCES game_rounds(id) ON DELETE CASCADE;


--
-- Name: game_score_entries game_score_entries_session_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_score_entries
    ADD CONSTRAINT game_score_entries_session_id_fkey FOREIGN KEY (session_id) REFERENCES game_sessions(id) ON DELETE CASCADE;


--
-- Name: game_sessions game_sessions_event_id_event_version_id_event_revision_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY game_sessions
    ADD CONSTRAINT game_sessions_event_id_event_version_id_event_revision_fkey FOREIGN KEY (event_id, event_version_id, event_revision) REFERENCES event_versions(event_id, id, revision) ON DELETE CASCADE;


--
-- Name: market_video_assets market_video_assets_event_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY market_video_assets
    ADD CONSTRAINT market_video_assets_event_id_fkey FOREIGN KEY (event_id) REFERENCES events(id) ON DELETE CASCADE;


--
-- Name: session_players session_players_session_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY session_players
    ADD CONSTRAINT session_players_session_id_fkey FOREIGN KEY (session_id) REFERENCES game_sessions(id) ON DELETE CASCADE;


--
-- Name: session_players session_players_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY session_players
    ADD CONSTRAINT session_players_user_id_fkey FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE SET NULL;


--
-- PostgreSQL database dump complete
--



-- Refresh tokens for sliding user sessions: only SHA-256 hashes are stored, tokens rotate on every refresh.
CREATE TABLE refresh_tokens (
    id uuid PRIMARY KEY,
    user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash bytea NOT NULL UNIQUE,
    family_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    replaced_by uuid REFERENCES refresh_tokens(id) ON DELETE SET NULL
);
CREATE INDEX refresh_tokens_user_family_idx ON refresh_tokens (user_id, family_id);
CREATE INDEX refresh_tokens_expires_at_idx ON refresh_tokens (expires_at);