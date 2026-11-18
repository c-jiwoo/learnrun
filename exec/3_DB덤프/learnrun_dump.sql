-- LearnRun PostgreSQL 16 덤프 (2026-11-18 11:38 KST, dev 서버 learnrun-postgres-1)
-- 1부: 전체 스키마(56개 테이블, Flyway 마이그레이션 결과)
--
-- PostgreSQL database dump
--

\restrict R771Inaesjxqy29IOyVUwPaZEekDfix86LulbhL4rpSW0zrFYTjDe7LBpphQ6NG

-- Dumped from database version 16.15 (Debian 16.15-1.pgdg13+2)
-- Dumped by pg_dump version 16.15 (Debian 16.15-1.pgdg13+2)

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: training; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA training;


--
-- Name: training_link; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA training_link;


--
-- Name: feedback_delete_review_items_of_request(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.feedback_delete_review_items_of_request() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    DELETE FROM feedback_review_items
    WHERE id IN (SELECT review_item_id FROM feedback_review_links WHERE request_id = OLD.id);
    RETURN OLD;
END;
$$;


--
-- Name: ladder_replacement_history_forbid_update(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.ladder_replacement_history_forbid_update() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    RAISE EXCEPTION 'ladder_replacement_history is append-only' USING ERRCODE = 'check_violation';
END;
$$;


--
-- Name: stage_journey_goal_valid(jsonb, text, text); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.stage_journey_goal_valid(goal jsonb, axis text, kind text) RETURNS boolean
    LANGUAGE sql IMMUTABLE PARALLEL SAFE
    AS $$
    SELECT COALESCE(
        jsonb_typeof(goal) = 'object' AND goal ->> 'axis' = axis AND (
            (axis = 'DURATION'
                AND jsonb_typeof(goal -> 'durationMs') = 'number'
                AND (goal ->> 'durationMs')::numeric > 0
                AND (goal ->> 'durationMs')::numeric <= 14400000
                AND ((kind = 'EXTEND'
                        AND goal - ARRAY['axis', 'durationMs', 'distanceMeters'] = '{}'::jsonb
                        AND jsonb_typeof(goal -> 'distanceMeters') = 'number'
                        AND (goal ->> 'distanceMeters')::numeric > 0)
                    OR (kind = 'HOLD' AND goal - ARRAY['axis', 'durationMs'] = '{}'::jsonb)))
            OR (axis = 'DISTANCE'
                AND jsonb_typeof(goal -> 'distanceMeters') = 'number'
                AND (goal ->> 'distanceMeters')::numeric > 0
                AND (goal ->> 'distanceMeters')::numeric <= 42195
                AND ((kind = 'REDUCE'
                        AND goal - ARRAY['axis', 'distanceMeters', 'targetTimeMs'] = '{}'::jsonb
                        AND jsonb_typeof(goal -> 'targetTimeMs') = 'number'
                        AND (goal ->> 'targetTimeMs')::numeric >= 1)
                    OR (kind = 'HOLD' AND goal - ARRAY['axis', 'distanceMeters'] = '{}'::jsonb)))
        ), false);
$$;


--
-- Name: stage_recognized_run_ids_are_set(uuid[]); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.stage_recognized_run_ids_are_set(ids uuid[]) RETURNS boolean
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
    AS $$
    SELECT cardinality(ids) = count(DISTINCT run_id) FROM unnest(ids) AS runs(run_id);
$$;


--
-- Name: weekly_report_delete_review_items_of_request(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.weekly_report_delete_review_items_of_request() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    DELETE FROM feedback_review_items
    WHERE id IN (SELECT review_item_id FROM weekly_report_review_links WHERE request_id = OLD.id);
    RETURN OLD;
END;
$$;


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: admin_audit_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.admin_audit_log (
    id uuid NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    operator_subject_hash text NOT NULL,
    operator_email text,
    kind text NOT NULL,
    target_user_id uuid,
    reason text,
    outcome text NOT NULL,
    failure_code text,
    trace_id text,
    CONSTRAINT admin_audit_log_action_reason_check CHECK (((kind <> ALL (ARRAY['REVOKE_SESSIONS'::text, 'REQUEST_DELETION'::text, 'SEND_WEEKLY_REPORT'::text, 'SEND_TEST_PUSH'::text, 'INJECT_RUNS'::text, 'COMPLETE_FIRST_ASSESSMENT'::text])) OR (reason IS NOT NULL))),
    CONSTRAINT admin_audit_log_failure_code_check CHECK (((outcome <> 'FAILED'::text) OR (failure_code IS NOT NULL))),
    CONSTRAINT admin_audit_log_kind_check CHECK ((kind = ANY (ARRAY['SEARCH'::text, 'VIEW_USER'::text, 'VIEW_ACTIVITY'::text, 'REVOKE_SESSIONS'::text, 'REQUEST_DELETION'::text, 'SEND_WEEKLY_REPORT'::text, 'SEND_TEST_PUSH'::text, 'INJECT_RUNS'::text, 'COMPLETE_FIRST_ASSESSMENT'::text]))),
    CONSTRAINT admin_audit_log_outcome_check CHECK ((outcome = ANY (ARRAY['SUCCEEDED'::text, 'FAILED'::text]))),
    CONSTRAINT admin_audit_log_reason_check CHECK (((char_length(reason) >= 1) AND (char_length(reason) <= 200))),
    CONSTRAINT admin_audit_log_search_target_check CHECK (((kind <> 'SEARCH'::text) OR (target_user_id IS NULL)))
);


--
-- Name: admin_qa_runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.admin_qa_runs (
    run_id uuid NOT NULL,
    operator_email text,
    injected_at timestamp with time zone NOT NULL
);


--
-- Name: auth_challenges; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.auth_challenges (
    id uuid NOT NULL,
    nonce_hash text NOT NULL,
    created_at timestamp with time zone NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    consumed_at timestamp with time zone,
    CONSTRAINT auth_challenges_expiry_check CHECK ((expires_at > created_at)),
    CONSTRAINT auth_challenges_nonce_hash_check CHECK ((nonce_hash ~ '^[0-9a-f]{64}$'::text))
);


--
-- Name: auth_sessions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.auth_sessions (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    family_id uuid NOT NULL,
    refresh_token_hash text NOT NULL,
    created_at timestamp with time zone NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    revoked_at timestamp with time zone,
    CONSTRAINT auth_sessions_expiry_check CHECK ((expires_at > created_at))
);


--
-- Name: change_log; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.change_log (
    user_id uuid NOT NULL,
    change_seq bigint NOT NULL,
    entity_type text NOT NULL,
    entity_id uuid NOT NULL,
    revision bigint NOT NULL,
    created_at timestamp with time zone NOT NULL,
    CONSTRAINT change_log_change_seq_check CHECK ((change_seq >= 1)),
    CONSTRAINT change_log_entity_type_check CHECK ((entity_type = ANY (ARRAY['PROFILE'::text, 'CONSENT'::text, 'RUN'::text, 'FOUNDATION'::text]))),
    CONSTRAINT change_log_revision_check CHECK ((revision >= 0))
);


--
-- Name: check_ins; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.check_ins (
    run_id uuid NOT NULL,
    pain boolean NOT NULL,
    pain_area text,
    fatigue integer NOT NULL,
    recorded_at timestamp with time zone NOT NULL,
    pain_areas text[] DEFAULT '{}'::text[] NOT NULL,
    CONSTRAINT check_ins_fatigue_check CHECK (((fatigue >= 1) AND (fatigue <= 5))),
    CONSTRAINT check_ins_pain_areas_check CHECK ((pain OR (cardinality(pain_areas) = 0)))
);


--
-- Name: consent_documents; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.consent_documents (
    kind text NOT NULL,
    text_version text NOT NULL,
    effective_at timestamp with time zone NOT NULL,
    required_for_signup boolean NOT NULL,
    body text NOT NULL,
    CONSTRAINT consent_documents_body_check CHECK ((char_length(body) > 0)),
    CONSTRAINT consent_documents_kind_check CHECK ((kind = ANY (ARRAY['AI_FEEDBACK'::text, 'TRAINING'::text]))),
    CONSTRAINT consent_documents_text_version_check CHECK ((char_length(text_version) > 0))
);


--
-- Name: consent_records; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.consent_records (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    kind text NOT NULL,
    text_version text NOT NULL,
    agreed_at timestamp with time zone NOT NULL,
    withdrawn_at timestamp with time zone,
    withdrawal_observed_at timestamp with time zone,
    server_received_at timestamp with time zone NOT NULL,
    CONSTRAINT consent_records_observed_needs_withdrawn_check CHECK (((withdrawal_observed_at IS NULL) OR (withdrawn_at IS NOT NULL))),
    CONSTRAINT consent_records_withdrawn_after_agreed_check CHECK (((withdrawn_at IS NULL) OR (withdrawn_at >= agreed_at)))
);


--
-- Name: deletion_challenges; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.deletion_challenges (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    token_hash text NOT NULL,
    created_at timestamp with time zone NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    consumed_at timestamp with time zone,
    purpose text DEFAULT 'DELETION'::text NOT NULL,
    CONSTRAINT deletion_challenges_expiry_check CHECK ((expires_at > created_at)),
    CONSTRAINT deletion_challenges_purpose_check CHECK ((purpose = ANY (ARRAY['DELETION'::text, 'DATA_RESET'::text]))),
    CONSTRAINT deletion_challenges_token_hash_check CHECK ((token_hash ~ '^[0-9a-f]{64}$'::text))
);


--
-- Name: distance_milestone_changes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.distance_milestone_changes (
    user_id uuid NOT NULL,
    change_seq bigint NOT NULL,
    milestone_id uuid NOT NULL,
    snapshot jsonb NOT NULL,
    CONSTRAINT distance_milestone_changes_change_seq_check CHECK ((change_seq > 0))
);


--
-- Name: distance_milestone_streams; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.distance_milestone_streams (
    user_id uuid NOT NULL,
    last_change_seq bigint NOT NULL,
    CONSTRAINT distance_milestone_streams_last_change_seq_check CHECK ((last_change_seq > 0))
);


--
-- Name: distance_milestones; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.distance_milestones (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    target_key text NOT NULL,
    catalog_version text NOT NULL,
    run_id uuid NOT NULL,
    cumulative_before_meters double precision NOT NULL,
    cumulative_after_meters double precision NOT NULL,
    reached_at timestamp with time zone NOT NULL,
    celebrated_at timestamp with time zone,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    change_seq bigint NOT NULL,
    CONSTRAINT distance_milestones_change_seq_check CHECK ((change_seq > 0)),
    CONSTRAINT distance_milestones_check CHECK (((cumulative_after_meters > cumulative_before_meters) AND (cumulative_after_meters < 'Infinity'::double precision))),
    CONSTRAINT distance_milestones_cumulative_before_meters_check CHECK (((cumulative_before_meters >= (0)::double precision) AND (cumulative_before_meters < 'Infinity'::double precision))),
    CONSTRAINT distance_milestones_revision_check CHECK ((revision > 0))
);


--
-- Name: engagement_change_seq; Type: SEQUENCE; Schema: public; Owner: -
--

CREATE SEQUENCE public.engagement_change_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: feedback_reactions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feedback_reactions (
    run_id uuid NOT NULL,
    user_id uuid NOT NULL,
    result_opened_at timestamp with time zone,
    shown_on_result_at timestamp with time zone,
    helpful_at timestamp with time zone,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT feedback_reactions_helpful_check CHECK (((helpful_at IS NULL) OR (shown_on_result_at IS NOT NULL))),
    CONSTRAINT feedback_reactions_revision_check CHECK ((revision >= 0))
);


--
-- Name: feedback_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feedback_requests (
    id uuid NOT NULL,
    run_id uuid NOT NULL,
    user_id uuid NOT NULL,
    status text NOT NULL,
    consent_id uuid,
    consent_text_version text,
    input_summary jsonb,
    prompt_version text NOT NULL,
    input_items_version text NOT NULL,
    validator_version text NOT NULL,
    coach_rules_version text NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone NOT NULL,
    first_sent_at timestamp with time zone,
    last_sent_at timestamp with time zone,
    completed_at timestamp with time zone,
    latency_ms bigint,
    lease_until timestamp with time zone,
    next_attempt_at timestamp with time zone,
    failure_reason text,
    validation jsonb,
    raw_response text,
    provider_name text NOT NULL,
    provider_model text,
    purged_at timestamp with time zone,
    purge_reason text,
    CONSTRAINT feedback_requests_attempts_check CHECK (((attempts >= 0) AND (attempts <= 2))),
    CONSTRAINT feedback_requests_completed_check CHECK (((status = ANY (ARRAY['PENDING'::text, 'REQUESTING'::text])) OR (completed_at IS NOT NULL))),
    CONSTRAINT feedback_requests_latency_ms_check CHECK ((latency_ms >= 0)),
    CONSTRAINT feedback_requests_purge_check CHECK (((purged_at IS NULL) = (purge_reason IS NULL))),
    CONSTRAINT feedback_requests_purge_reason_check CHECK ((purge_reason = ANY (ARRAY['RETENTION'::text, 'CONSENT_WITHDRAWN'::text]))),
    CONSTRAINT feedback_requests_status_check CHECK ((status = ANY (ARRAY['PENDING'::text, 'REQUESTING'::text, 'GENERATED'::text, 'FAILED'::text, 'TIMED_OUT'::text, 'REJECTED'::text, 'NO_CONSENT'::text, 'PAUSED'::text])))
);


--
-- Name: feedback_results; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feedback_results (
    run_id uuid NOT NULL,
    user_id uuid NOT NULL,
    status text NOT NULL,
    sentences jsonb DEFAULT '[]'::jsonb NOT NULL,
    display_on_result boolean DEFAULT false NOT NULL,
    requested_at timestamp with time zone,
    generated_at timestamp with time zone,
    hidden_at timestamp with time zone,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    change_seq bigint NOT NULL,
    format_version text DEFAULT 'SENTENCES_V1'::text NOT NULL,
    sections jsonb,
    recommendation_reason text,
    recommendation_reason_status text,
    recommendation_basis jsonb,
    placement boolean DEFAULT false NOT NULL,
    CONSTRAINT feedback_results_basis_check CHECK (((recommendation_basis IS NULL) OR (jsonb_typeof(recommendation_basis) = 'object'::text))),
    CONSTRAINT feedback_results_change_seq_check CHECK ((change_seq >= 1)),
    CONSTRAINT feedback_results_format_sentences_check CHECK (((format_version = 'SENTENCES_V1'::text) OR (jsonb_array_length(sentences) = 0))),
    CONSTRAINT feedback_results_format_version_check CHECK ((format_version = ANY (ARRAY['SENTENCES_V1'::text, 'SECTIONS_V1'::text]))),
    CONSTRAINT feedback_results_hidden_check CHECK (((status = 'HIDDEN'::text) = (hidden_at IS NOT NULL))),
    CONSTRAINT feedback_results_reason_check CHECK (((recommendation_reason IS NULL) OR ((status = 'GENERATED'::text) AND (recommendation_reason_status = 'GENERATED'::text) AND (recommendation_basis IS NOT NULL)))),
    CONSTRAINT feedback_results_reason_status_check CHECK ((recommendation_reason_status = ANY (ARRAY['GENERATED'::text, 'REJECTED'::text, 'HIDDEN'::text]))),
    CONSTRAINT feedback_results_revision_check CHECK ((revision >= 0)),
    CONSTRAINT feedback_results_sections_check CHECK (((sections IS NULL) OR ((format_version = 'SECTIONS_V1'::text) AND (status = 'GENERATED'::text) AND (jsonb_typeof(sections) = 'object'::text) AND (sections ?& ARRAY['good'::text, 'shortfall'::text, 'next'::text])))),
    CONSTRAINT feedback_results_sentences_check CHECK (((jsonb_typeof(sentences) = 'array'::text) AND (jsonb_array_length(sentences) <= 2) AND ((status = ANY (ARRAY['GENERATED'::text, 'HIDDEN'::text])) OR (jsonb_array_length(sentences) = 0)))),
    CONSTRAINT feedback_results_status_check CHECK ((status = ANY (ARRAY['PENDING'::text, 'REQUESTING'::text, 'GENERATED'::text, 'FAILED'::text, 'TIMED_OUT'::text, 'REJECTED'::text, 'NO_CONSENT'::text, 'PAUSED'::text, 'HIDDEN'::text])))
);


--
-- Name: feedback_review_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feedback_review_history (
    id uuid NOT NULL,
    review_item_id uuid NOT NULL,
    actor_subject_hash text NOT NULL,
    judged_at timestamp with time zone NOT NULL,
    verdict text NOT NULL,
    reason text,
    note text,
    hide_requested boolean NOT NULL,
    CONSTRAINT feedback_review_history_actor_subject_hash_check CHECK ((actor_subject_hash ~ '^[0-9a-f]{64}$'::text)),
    CONSTRAINT feedback_review_history_hide_check CHECK (((NOT hide_requested) OR (verdict = 'UNSUITABLE'::text))),
    CONSTRAINT feedback_review_history_note_check CHECK ((char_length(note) <= 500)),
    CONSTRAINT feedback_review_history_reason_check CHECK ((reason = ANY (ARRAY['FORBIDDEN_EXPRESSION'::text, 'FACT_MISMATCH'::text, 'ACTION_MISMATCH'::text, 'NUMBER_MISMATCH'::text, 'TONE'::text, 'OTHER'::text]))),
    CONSTRAINT feedback_review_history_verdict_check CHECK ((verdict = ANY (ARRAY['SUITABLE'::text, 'UNSUITABLE'::text])))
);


--
-- Name: feedback_review_items; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feedback_review_items (
    id uuid NOT NULL,
    sample_id uuid NOT NULL,
    sentences jsonb NOT NULL,
    input_summary jsonb,
    prompt_version text NOT NULL,
    validator_version text NOT NULL,
    verdict text,
    reason text,
    note text,
    judged_at timestamp with time zone,
    status text,
    latency_ms bigint,
    failure_reason text,
    coach_rules_version text,
    kind text DEFAULT 'RUN_REPORT'::text NOT NULL,
    sections jsonb,
    weekly_sections jsonb,
    recommendation_reason text,
    recommendation_basis jsonb,
    CONSTRAINT feedback_review_items_judged_check CHECK (((verdict IS NULL) = (judged_at IS NULL))),
    CONSTRAINT feedback_review_items_kind_check CHECK ((kind = ANY (ARRAY['RUN_REPORT'::text, 'WEEKLY_REPORT'::text]))),
    CONSTRAINT feedback_review_items_kind_sections_check CHECK ((((sections IS NULL) OR (kind = 'RUN_REPORT'::text)) AND ((weekly_sections IS NULL) OR (kind = 'WEEKLY_REPORT'::text)))),
    CONSTRAINT feedback_review_items_latency_ms_check CHECK (((latency_ms IS NULL) OR (latency_ms >= 0))),
    CONSTRAINT feedback_review_items_reason_check CHECK ((reason = ANY (ARRAY['FORBIDDEN_EXPRESSION'::text, 'FACT_MISMATCH'::text, 'ACTION_MISMATCH'::text, 'NUMBER_MISMATCH'::text, 'TONE'::text, 'OTHER'::text]))),
    CONSTRAINT feedback_review_items_recommendation_basis_check CHECK (((recommendation_basis IS NULL) OR (jsonb_typeof(recommendation_basis) = 'object'::text))),
    CONSTRAINT feedback_review_items_sections_check CHECK (((sections IS NULL) OR (jsonb_typeof(sections) = 'object'::text))),
    CONSTRAINT feedback_review_items_sentences_check CHECK ((jsonb_typeof(sentences) = 'array'::text)),
    CONSTRAINT feedback_review_items_verdict_check CHECK ((verdict = ANY (ARRAY['SUITABLE'::text, 'UNSUITABLE'::text]))),
    CONSTRAINT feedback_review_items_weekly_sections_check CHECK (((weekly_sections IS NULL) OR (jsonb_typeof(weekly_sections) = 'object'::text)))
);


--
-- Name: feedback_review_links; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feedback_review_links (
    review_item_id uuid NOT NULL,
    request_id uuid NOT NULL
);


--
-- Name: feedback_review_samples; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feedback_review_samples (
    id uuid NOT NULL,
    drawn_at timestamp with time zone NOT NULL,
    reviewer_subject_hash text NOT NULL,
    period_from timestamp with time zone NOT NULL,
    period_to timestamp with time zone NOT NULL,
    size integer NOT NULL,
    CONSTRAINT feedback_review_samples_period_check CHECK ((period_from <= period_to)),
    CONSTRAINT feedback_review_samples_size_check CHECK ((size > 0))
);


--
-- Name: feedback_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feedback_settings (
    singleton boolean DEFAULT true NOT NULL,
    generation_enabled boolean NOT NULL,
    changed_at timestamp with time zone NOT NULL,
    changed_by text NOT NULL,
    reason text,
    weekly_generation_enabled boolean DEFAULT true NOT NULL,
    CONSTRAINT feedback_settings_singleton_check CHECK (singleton)
);


--
-- Name: feedback_settings_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.feedback_settings_history (
    id uuid NOT NULL,
    generation_enabled boolean NOT NULL,
    changed_at timestamp with time zone NOT NULL,
    changed_by text NOT NULL,
    reason text,
    target text DEFAULT 'RUN_REPORT'::text NOT NULL,
    CONSTRAINT feedback_settings_history_target_check CHECK ((target = ANY (ARRAY['RUN_REPORT'::text, 'WEEKLY_REPORT'::text])))
);


--
-- Name: flyway_schema_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.flyway_schema_history (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


--
-- Name: goal_change_reservations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.goal_change_reservations (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    field text NOT NULL,
    previous_value jsonb NOT NULL,
    new_value jsonb NOT NULL,
    changed_at timestamp with time zone NOT NULL,
    effective_on date NOT NULL,
    zone_id text NOT NULL,
    status text NOT NULL,
    applied_at timestamp with time zone,
    cancelled_at timestamp with time zone,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT goal_change_reservations_effective_on_check CHECK ((EXTRACT(isodow FROM effective_on) = (1)::numeric)),
    CONSTRAINT goal_change_reservations_field_check CHECK ((field = ANY (ARRAY['AXIS'::text, 'GOAL'::text, 'WEEKLY_FREQUENCY'::text]))),
    CONSTRAINT goal_change_reservations_revision_check CHECK ((revision >= 0)),
    CONSTRAINT goal_change_reservations_status_check CHECK ((status = ANY (ARRAY['PENDING'::text, 'APPLIED'::text, 'CANCELLED'::text]))),
    CONSTRAINT goal_change_reservations_status_timestamps_check CHECK ((((status = 'PENDING'::text) AND (applied_at IS NULL) AND (cancelled_at IS NULL)) OR ((status = 'APPLIED'::text) AND (applied_at IS NOT NULL) AND (cancelled_at IS NULL)) OR ((status = 'CANCELLED'::text) AND (cancelled_at IS NOT NULL) AND (applied_at IS NULL)))),
    CONSTRAINT goal_change_reservations_zone_id_check CHECK ((char_length(zone_id) > 0))
);


--
-- Name: journeys; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.journeys (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    kind text NOT NULL,
    axis text NOT NULL,
    fixed_goal jsonb NOT NULL,
    final_goal jsonb NOT NULL,
    ladder_id uuid NOT NULL,
    stage_count integer NOT NULL,
    start_basis text NOT NULL,
    start_basis_id uuid,
    started_at timestamp with time zone NOT NULL,
    ended_at timestamp with time zone,
    end_reason text,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT journeys_axis_check CHECK ((axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text]))),
    CONSTRAINT journeys_end_check CHECK (((ended_at IS NULL) = (end_reason IS NULL))),
    CONSTRAINT journeys_end_reason_check CHECK ((end_reason = ANY (ARRAY['NEXT_JOURNEY'::text, 'GOAL_CHANGE'::text, 'REASSESSMENT'::text]))),
    CONSTRAINT journeys_ended_after_started_check CHECK (((ended_at IS NULL) OR (ended_at >= started_at))),
    CONSTRAINT journeys_kind_axis_check CHECK ((((kind = 'EXTEND'::text) AND (axis = 'DURATION'::text)) OR ((kind = 'REDUCE'::text) AND (axis = 'DISTANCE'::text)) OR (kind = 'HOLD'::text))),
    CONSTRAINT journeys_kind_check CHECK ((kind = ANY (ARRAY['EXTEND'::text, 'REDUCE'::text, 'HOLD'::text]))),
    CONSTRAINT journeys_revision_check CHECK ((revision >= 0)),
    CONSTRAINT journeys_stage_count_check CHECK (((stage_count >= 1) AND (stage_count <= 30))),
    CONSTRAINT journeys_start_basis_check CHECK ((start_basis = ANY (ARRAY['MEASUREMENT'::text, 'PREVIOUS_JOURNEY'::text, 'GOAL_CHANGE'::text])))
);


--
-- Name: ladder_replacement_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ladder_replacement_history (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    previous_ladder_id uuid NOT NULL,
    new_ladder_id uuid NOT NULL,
    reason text NOT NULL,
    reference_run_id uuid,
    goal_change_reservation_id uuid,
    selected_at timestamp with time zone NOT NULL,
    applied_at timestamp with time zone NOT NULL,
    applied_week date NOT NULL,
    previous_last_stage_number integer NOT NULL,
    new_start_stage_number integer NOT NULL,
    new_axis text NOT NULL,
    new_goal jsonb NOT NULL,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    profile_change_id uuid,
    previous_journey_id uuid,
    new_journey_id uuid,
    new_journey_kind text,
    reference_measurement_id uuid,
    CONSTRAINT ladder_replacement_history_applied_week_check CHECK ((EXTRACT(isodow FROM applied_week) = (1)::numeric)),
    CONSTRAINT ladder_replacement_history_new_axis_check CHECK ((new_axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text, 'RECORD'::text, 'WEIGHT'::text]))),
    CONSTRAINT ladder_replacement_history_new_journey_check CHECK (((new_journey_id IS NULL) = (new_journey_kind IS NULL))),
    CONSTRAINT ladder_replacement_history_new_journey_kind_check CHECK ((new_journey_kind = ANY (ARRAY['EXTEND'::text, 'REDUCE'::text, 'HOLD'::text]))),
    CONSTRAINT ladder_replacement_history_next_journey_check CHECK (((reason <> 'NEXT_JOURNEY'::text) OR ((new_journey_id IS NOT NULL) AND (previous_journey_id IS NOT NULL)))),
    CONSTRAINT ladder_replacement_history_previous_last_stage_number_check CHECK ((previous_last_stage_number >= 1)),
    CONSTRAINT ladder_replacement_history_reason_check CHECK ((reason = ANY (ARRAY['REASSESSMENT'::text, 'GOAL_CHANGE'::text, 'NEXT_JOURNEY'::text]))),
    CONSTRAINT ladder_replacement_history_reason_reference_check CHECK ((((reason = 'REASSESSMENT'::text) AND (reference_run_id IS NOT NULL) AND (profile_change_id IS NULL)) OR ((reason = 'GOAL_CHANGE'::text) AND (((goal_change_reservation_id IS NOT NULL) AND (profile_change_id IS NULL)) OR ((goal_change_reservation_id IS NULL) AND (profile_change_id IS NOT NULL) AND ((reference_run_id IS NOT NULL) OR (reference_measurement_id IS NOT NULL))))) OR ((reason = 'NEXT_JOURNEY'::text) AND (reference_run_id IS NOT NULL) AND (goal_change_reservation_id IS NULL) AND (profile_change_id IS NULL)))),
    CONSTRAINT ladder_replacement_history_revision_check CHECK ((revision >= 0)),
    CONSTRAINT ladder_replacement_history_start_check CHECK ((((new_journey_id IS NOT NULL) AND (new_start_stage_number = 1)) OR ((new_journey_id IS NULL) AND (new_start_stage_number = (previous_last_stage_number + 1)))))
);


--
-- Name: ladder_reservations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ladder_reservations (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    measurement_id uuid NOT NULL,
    axis text NOT NULL,
    goal jsonb,
    recommended_first_goal jsonb NOT NULL,
    reason text NOT NULL,
    recommended_pace jsonb NOT NULL,
    choice text,
    selected_first_goal jsonb,
    selected_at timestamp with time zone,
    boundary text NOT NULL,
    status text NOT NULL,
    applied_ladder_id uuid,
    start_stage_number integer,
    applied_at timestamp with time zone,
    applied_week date,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    applied_journey_id uuid,
    journey_kind text,
    CONSTRAINT ladder_reservations_applied_check CHECK (((status <> 'APPLIED'::text) OR ((applied_ladder_id IS NOT NULL) AND (start_stage_number IS NOT NULL) AND (applied_at IS NOT NULL) AND (applied_week IS NOT NULL)))),
    CONSTRAINT ladder_reservations_applied_week_check CHECK ((EXTRACT(isodow FROM applied_week) = (1)::numeric)),
    CONSTRAINT ladder_reservations_awaiting_check CHECK (((status <> 'AWAITING_SELECTION'::text) OR ((choice IS NULL) AND (selected_first_goal IS NULL) AND (selected_at IS NULL)))),
    CONSTRAINT ladder_reservations_axis_check CHECK ((axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text, 'RECORD'::text, 'WEIGHT'::text]))),
    CONSTRAINT ladder_reservations_boundary_check CHECK ((boundary = ANY (ARRAY['INITIAL_SELECTION'::text, 'NEXT_STAGE_RUN'::text]))),
    CONSTRAINT ladder_reservations_choice_check CHECK ((choice = ANY (ARRAY['DEFAULT'::text, 'EASIER'::text, 'KEEP'::text]))),
    CONSTRAINT ladder_reservations_journey_kind_check CHECK ((journey_kind = ANY (ARRAY['EXTEND'::text, 'REDUCE'::text, 'HOLD'::text]))),
    CONSTRAINT ladder_reservations_keep_check CHECK (((choice IS DISTINCT FROM 'KEEP'::text) OR (boundary = 'NEXT_STAGE_RUN'::text))),
    CONSTRAINT ladder_reservations_kept_check CHECK (((status <> 'KEPT'::text) OR (choice = 'KEEP'::text))),
    CONSTRAINT ladder_reservations_revision_check CHECK ((revision >= 0)),
    CONSTRAINT ladder_reservations_selection_check CHECK (((status <> ALL (ARRAY['RESERVED'::text, 'APPLIED'::text, 'KEPT'::text])) OR ((choice IS NOT NULL) AND (selected_first_goal IS NOT NULL) AND (selected_at IS NOT NULL)))),
    CONSTRAINT ladder_reservations_start_stage_number_check CHECK ((start_stage_number >= 1)),
    CONSTRAINT ladder_reservations_status_check CHECK ((status = ANY (ARRAY['AWAITING_SELECTION'::text, 'RESERVED'::text, 'APPLIED'::text, 'CANCELLED'::text, 'KEPT'::text])))
);


--
-- Name: measurement_results; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.measurement_results (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    run_id uuid NOT NULL,
    type text NOT NULL,
    configuration text NOT NULL,
    sustained_ms bigint NOT NULL,
    distance_meters double precision NOT NULL,
    comfortable_pace_sec_per_km double precision,
    end_reason text NOT NULL,
    perceived_exertion integer,
    valid boolean NOT NULL,
    invalid_reason text,
    measured_at timestamp with time zone NOT NULL,
    axis text NOT NULL,
    goal jsonb,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    estimated_target_time_ms bigint,
    stage_rule_version text,
    CONSTRAINT measurement_results_axis_check CHECK ((axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text, 'RECORD'::text, 'WEIGHT'::text]))),
    CONSTRAINT measurement_results_comfortable_pace_sec_per_km_check CHECK ((comfortable_pace_sec_per_km > (0)::double precision)),
    CONSTRAINT measurement_results_configuration_check CHECK ((configuration = ANY (ARRAY['WALK_RUN'::text, 'COMFORTABLE'::text]))),
    CONSTRAINT measurement_results_distance_meters_check CHECK ((distance_meters >= (0)::double precision)),
    CONSTRAINT measurement_results_end_reason_check CHECK ((end_reason = ANY (ARRAY['USER'::text, 'STOP'::text, 'GOAL'::text, 'SAFETY_LIMIT'::text, 'APP_EXIT'::text, 'PERMISSION_REVOKED'::text]))),
    CONSTRAINT measurement_results_estimated_target_time_ms_check CHECK ((estimated_target_time_ms >= 1)),
    CONSTRAINT measurement_results_perceived_exertion_check CHECK (((perceived_exertion >= 1) AND (perceived_exertion <= 5))),
    CONSTRAINT measurement_results_revision_check CHECK ((revision >= 0)),
    CONSTRAINT measurement_results_stage_rule_version_check CHECK ((char_length(btrim(stage_rule_version)) > 0)),
    CONSTRAINT measurement_results_sustained_ms_check CHECK ((sustained_ms >= 0)),
    CONSTRAINT measurement_results_type_check CHECK ((type = ANY (ARRAY['FIRST'::text, 'REASSESSMENT'::text]))),
    CONSTRAINT measurement_results_validity_check CHECK (((valid AND (perceived_exertion IS NOT NULL) AND (invalid_reason IS NULL)) OR ((NOT valid) AND (perceived_exertion IS NULL) AND (invalid_reason IS NOT NULL))))
);


--
-- Name: nickname_migration_v52_backup; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.nickname_migration_v52_backup (
    user_id uuid NOT NULL,
    old_nickname text NOT NULL,
    new_nickname text NOT NULL,
    changed_at timestamp with time zone NOT NULL
);


--
-- Name: notification_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.notification_settings (
    user_id uuid NOT NULL,
    enabled boolean NOT NULL,
    notification_device_id uuid,
    last_sent_on date,
    revision bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT notification_settings_device_check CHECK (((NOT enabled) OR (notification_device_id IS NOT NULL))),
    CONSTRAINT notification_settings_revision_check CHECK ((revision >= 0))
);


--
-- Name: onboarding_progress; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.onboarding_progress (
    user_id uuid NOT NULL,
    last_saved_step text,
    started_at timestamp with time zone NOT NULL,
    last_saved_at timestamp with time zone,
    completed_at timestamp with time zone,
    recommended_axis text,
    axis_kept_default boolean,
    recommended_weekly_frequency integer,
    weekly_frequency_kept_default boolean,
    reminder_outcome text,
    revision bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT onboarding_progress_completed_check CHECK (((last_saved_step = 'COMPLETED'::text) = (completed_at IS NOT NULL))),
    CONSTRAINT onboarding_progress_last_saved_step_check CHECK ((last_saved_step = ANY (ARRAY['EXPERIENCE'::text, 'GOAL'::text, 'WEEKLY_FREQUENCY'::text, 'REMINDER'::text, 'COMPLETED'::text]))),
    CONSTRAINT onboarding_progress_recommended_axis_check CHECK ((recommended_axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text, 'RECORD'::text, 'WEIGHT'::text]))),
    CONSTRAINT onboarding_progress_recommended_weekly_frequency_check CHECK (((recommended_weekly_frequency >= 1) AND (recommended_weekly_frequency <= 7))),
    CONSTRAINT onboarding_progress_reminder_outcome_check CHECK ((reminder_outcome = ANY (ARRAY['ENABLED'::text, 'SKIPPED'::text]))),
    CONSTRAINT onboarding_progress_revision_check CHECK ((revision >= 0))
);


--
-- Name: operator_sessions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.operator_sessions (
    id uuid NOT NULL,
    subject_hash text NOT NULL,
    email text,
    created_at timestamp with time zone NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    revoked_at timestamp with time zone,
    CONSTRAINT operator_sessions_expiry_check CHECK ((expires_at > created_at))
);


--
-- Name: push_devices; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.push_devices (
    user_id uuid NOT NULL,
    device_id uuid NOT NULL,
    platform text NOT NULL,
    fcm_token text NOT NULL,
    app_version text NOT NULL,
    registered_at timestamp with time zone NOT NULL,
    last_seen_at timestamp with time zone NOT NULL,
    CONSTRAINT push_devices_app_version_check CHECK ((char_length(app_version) <= 64)),
    CONSTRAINT push_devices_check CHECK ((last_seen_at >= registered_at)),
    CONSTRAINT push_devices_fcm_token_check CHECK (((char_length(fcm_token) >= 1) AND (char_length(fcm_token) <= 4096))),
    CONSTRAINT push_devices_platform_check CHECK ((platform = 'ANDROID'::text))
);


--
-- Name: reminder_logs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.reminder_logs (
    user_id uuid NOT NULL,
    device_id uuid NOT NULL,
    local_date date NOT NULL,
    fired_at timestamp with time zone NOT NULL,
    scheduled_for timestamp with time zone NOT NULL,
    posted_at timestamp with time zone,
    outcome text NOT NULL,
    run_kind_shown text,
    lookback_included boolean NOT NULL,
    exact boolean NOT NULL,
    received_at timestamp with time zone NOT NULL,
    CONSTRAINT reminder_logs_outcome_check CHECK ((outcome = ANY (ARRAY['SENT'::text, 'SKIPPED_NOT_ACTIVE'::text, 'SKIPPED_NOT_SELECTED_DAY'::text, 'MISSED_LATE'::text, 'SKIPPED_NO_PERMISSION'::text, 'SKIPPED_NO_STAGE'::text, 'SKIPPED_ALREADY_SENT'::text, 'SKIPPED_RAN_TODAY'::text, 'SKIPPED_WEEK_DONE'::text]))),
    CONSTRAINT reminder_logs_posted_check CHECK (((outcome = 'SENT'::text) = (posted_at IS NOT NULL))),
    CONSTRAINT reminder_logs_run_kind_shown_check CHECK ((run_kind_shown = ANY (ARRAY['MAINTENANCE'::text, 'CHALLENGE'::text])))
);


--
-- Name: run_calorie_estimates; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.run_calorie_estimates (
    run_id uuid NOT NULL,
    weight_kg numeric(6,2) NOT NULL,
    weight_source text NOT NULL,
    moving_ms bigint NOT NULL,
    pace_sec_per_km double precision,
    met_version text NOT NULL,
    calories_kcal double precision NOT NULL,
    calculated_at timestamp with time zone NOT NULL,
    CONSTRAINT run_calorie_estimates_calories_kcal_check CHECK ((calories_kcal >= (0)::double precision)),
    CONSTRAINT run_calorie_estimates_moving_ms_check CHECK ((moving_ms >= 0)),
    CONSTRAINT run_calorie_estimates_pace_sec_per_km_check CHECK ((pace_sec_per_km > (0)::double precision)),
    CONSTRAINT run_calorie_estimates_weight_kg_check CHECK ((weight_kg > (0)::numeric)),
    CONSTRAINT run_calorie_estimates_weight_source_check CHECK ((weight_source = ANY (ARRAY['PROFILE'::text, 'DEFAULT'::text])))
);


--
-- Name: run_fixed_time_distance_measurements; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.run_fixed_time_distance_measurements (
    run_id uuid NOT NULL,
    fixed_duration_ms bigint NOT NULL,
    distance_meters double precision NOT NULL,
    reached_at timestamp with time zone NOT NULL,
    calculated_at timestamp with time zone NOT NULL,
    rule_version text NOT NULL,
    CONSTRAINT run_fixed_time_distance_measurements_distance_meters_check CHECK ((distance_meters >= (0)::double precision)),
    CONSTRAINT run_fixed_time_distance_measurements_fixed_duration_ms_check CHECK ((fixed_duration_ms > 0))
);


--
-- Name: run_target_distance_measurements; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.run_target_distance_measurements (
    run_id uuid NOT NULL,
    target_distance_meters double precision NOT NULL,
    moving_ms bigint NOT NULL,
    reached_at timestamp with time zone NOT NULL,
    calculated_at timestamp with time zone NOT NULL,
    rule_version text NOT NULL,
    CONSTRAINT run_target_distance_measurements_moving_ms_check CHECK ((moving_ms >= 0)),
    CONSTRAINT run_target_distance_measurements_target_distance_meters_check CHECK ((target_distance_meters > (0)::double precision))
);


--
-- Name: runs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.runs (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    contract_version text NOT NULL,
    kind text NOT NULL,
    mode text NOT NULL,
    started_at timestamp with time zone NOT NULL,
    zone_id text NOT NULL,
    local_date date NOT NULL,
    belonging_week date NOT NULL,
    judgement_status text DEFAULT 'PENDING'::text NOT NULL,
    start_snapshot jsonb NOT NULL,
    tracking jsonb,
    report jsonb,
    judgement jsonb,
    start_revision bigint DEFAULT 0 NOT NULL,
    tracking_revision bigint DEFAULT 0 NOT NULL,
    report_revision bigint DEFAULT 0 NOT NULL,
    judgement_revision bigint DEFAULT 0 NOT NULL,
    revision bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    completed boolean,
    ended_at timestamp with time zone,
    supplemented_groups text[] DEFAULT '{}'::text[] NOT NULL,
    expired_at timestamp with time zone,
    CONSTRAINT runs_belonging_week_check CHECK ((EXTRACT(isodow FROM belonging_week) = (1)::numeric)),
    CONSTRAINT runs_belonging_week_range_check CHECK (((belonging_week <= local_date) AND ((local_date - belonging_week) < 7))),
    CONSTRAINT runs_contract_version_check CHECK ((contract_version = ANY (ARRAY['1.0.0'::text, '1.1.0'::text]))),
    CONSTRAINT runs_ended_after_started_check CHECK (((ended_at IS NULL) OR (ended_at >= started_at))),
    CONSTRAINT runs_judgement_revision_check CHECK ((judgement_revision >= 0)),
    CONSTRAINT runs_judgement_status_check CHECK ((judgement_status = ANY (ARRAY['PENDING'::text, 'PASSED'::text, 'FAILED'::text, 'NOT_APPLICABLE'::text]))),
    CONSTRAINT runs_kind_check CHECK ((kind = ANY (ARRAY['ASSESSMENT'::text, 'MAINTENANCE'::text, 'CHALLENGE'::text]))),
    CONSTRAINT runs_mode_check CHECK ((mode = ANY (ARRAY['PHONE'::text, 'PHONE_WATCH'::text, 'WATCH'::text]))),
    CONSTRAINT runs_report_revision_check CHECK ((report_revision >= 0)),
    CONSTRAINT runs_revision_check CHECK ((revision >= 0)),
    CONSTRAINT runs_start_revision_check CHECK ((start_revision >= 0)),
    CONSTRAINT runs_supplemented_after_end_check CHECK (((cardinality(supplemented_groups) = 0) OR (ended_at IS NOT NULL))),
    CONSTRAINT runs_supplemented_groups_check CHECK ((supplemented_groups <@ ARRAY['GAP'::text, 'FATIGUE'::text, 'HEART_RATE'::text, 'CADENCE'::text])),
    CONSTRAINT runs_tracking_revision_check CHECK ((tracking_revision >= 0)),
    CONSTRAINT runs_zone_id_check CHECK ((char_length(zone_id) > 0))
);


--
-- Name: stage_ladders; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.stage_ladders (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    axis text NOT NULL,
    target_distance_meters double precision,
    source text NOT NULL,
    ladder_reservation_id uuid,
    goal_change_reservation_id uuid,
    basis_run_id uuid,
    basis_measurement_id uuid,
    first_stage_number integer NOT NULL,
    first_stage_goal jsonb NOT NULL,
    first_pace_range jsonb NOT NULL,
    max_stage_number integer NOT NULL,
    rule_version text NOT NULL,
    created_at timestamp with time zone NOT NULL,
    applied_at timestamp with time zone NOT NULL,
    revision bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    profile_change_id uuid,
    applied_profile_goal jsonb,
    journey_id uuid,
    journey_index integer,
    kind text,
    fixed_duration_ms bigint,
    final_target_distance_meters double precision,
    final_target_record_ms bigint,
    journey_goal jsonb,
    intermediate_goal boolean,
    previous_ladder_id uuid,
    start_vdot double precision,
    first_gap double precision,
    CONSTRAINT stage_ladders_axis_check CHECK ((axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text, 'RECORD'::text]))),
    CONSTRAINT stage_ladders_final_target_distance_meters_check CHECK (((final_target_distance_meters > (0)::double precision) AND (final_target_distance_meters < 'Infinity'::double precision))),
    CONSTRAINT stage_ladders_final_target_record_ms_check CHECK ((final_target_record_ms >= 1)),
    CONSTRAINT stage_ladders_first_gap_check CHECK (((first_gap >= (0)::double precision) AND (first_gap < 'Infinity'::double precision))),
    CONSTRAINT stage_ladders_first_stage_number_check CHECK ((first_stage_number >= 1)),
    CONSTRAINT stage_ladders_fixed_duration_ms_check CHECK (((fixed_duration_ms >= 60000) AND (fixed_duration_ms <= 14400000))),
    CONSTRAINT stage_ladders_goal_check CHECK ((((journey_id IS NOT NULL) AND public.stage_journey_goal_valid(first_stage_goal, axis, kind)) OR ((journey_id IS NULL) AND COALESCE(((jsonb_typeof(first_stage_goal) = 'object'::text) AND ((first_stage_goal ->> 'axis'::text) = axis) AND (((axis = 'DURATION'::text) AND ((first_stage_goal - ARRAY['axis'::text, 'durationMs'::text]) = '{}'::jsonb) AND (jsonb_typeof((first_stage_goal -> 'durationMs'::text)) = 'number'::text) AND ((((first_stage_goal ->> 'durationMs'::text))::numeric >= (60000)::numeric) AND (((first_stage_goal ->> 'durationMs'::text))::numeric <= (14400000)::numeric))) OR ((axis = 'DISTANCE'::text) AND ((first_stage_goal - ARRAY['axis'::text, 'distanceMeters'::text]) = '{}'::jsonb) AND (jsonb_typeof((first_stage_goal -> 'distanceMeters'::text)) = 'number'::text) AND ((((first_stage_goal ->> 'distanceMeters'::text))::numeric >= (100)::numeric) AND (((first_stage_goal ->> 'distanceMeters'::text))::numeric <= (42195)::numeric))) OR ((axis = 'RECORD'::text) AND ((first_stage_goal - ARRAY['axis'::text, 'distanceMeters'::text, 'targetTimeMs'::text]) = '{}'::jsonb) AND (jsonb_typeof((first_stage_goal -> 'distanceMeters'::text)) = 'number'::text) AND (((first_stage_goal ->> 'distanceMeters'::text))::double precision = target_distance_meters) AND (jsonb_typeof((first_stage_goal -> 'targetTimeMs'::text)) = 'number'::text) AND (((first_stage_goal ->> 'targetTimeMs'::text))::numeric >= (1000)::numeric)))), false)))),
    CONSTRAINT stage_ladders_initial_number_check CHECK (((source <> 'FIRST_ASSESSMENT'::text) OR (first_stage_number = 1))),
    CONSTRAINT stage_ladders_journey_fields_check CHECK ((((journey_id IS NULL) AND (journey_index IS NULL) AND (kind IS NULL) AND (fixed_duration_ms IS NULL) AND (final_target_distance_meters IS NULL) AND (final_target_record_ms IS NULL) AND (journey_goal IS NULL) AND (intermediate_goal IS NULL) AND (previous_ladder_id IS NULL) AND (start_vdot IS NULL) AND (first_gap IS NULL) AND (source = ANY (ARRAY['FIRST_ASSESSMENT'::text, 'REASSESSMENT'::text, 'GOAL_CHANGE'::text]))) OR ((journey_id IS NOT NULL) AND (journey_index IS NOT NULL) AND (kind IS NOT NULL) AND (journey_goal IS NOT NULL) AND (intermediate_goal IS NOT NULL) AND (first_gap IS NOT NULL) AND (axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text])) AND (first_stage_number = 1) AND (((kind = 'EXTEND'::text) AND (axis = 'DURATION'::text)) OR ((kind = 'REDUCE'::text) AND (axis = 'DISTANCE'::text)) OR (kind = 'HOLD'::text)) AND (((axis = 'DURATION'::text) AND (fixed_duration_ms IS NOT NULL) AND (final_target_record_ms IS NULL)) OR ((axis = 'DISTANCE'::text) AND (fixed_duration_ms IS NULL) AND (final_target_distance_meters IS NULL))) AND (((kind = 'HOLD'::text) AND (start_vdot IS NULL) AND (first_gap <= (0.10)::double precision)) OR ((kind <> 'HOLD'::text) AND (start_vdot IS NOT NULL) AND (first_gap <= (1.0)::double precision))) AND ((first_gap = (0)::double precision) = (max_stage_number = 1)) AND ((source = ANY (ARRAY['FIRST_ASSESSMENT'::text, 'LEGACY_RESET'::text])) = (previous_ladder_id IS NULL)) AND ((previous_ladder_id IS NULL) = (journey_index = 1)) AND public.stage_journey_goal_valid(journey_goal, axis, kind)))),
    CONSTRAINT stage_ladders_journey_index_check CHECK ((journey_index >= 1)),
    CONSTRAINT stage_ladders_kind_check CHECK ((kind = ANY (ARRAY['EXTEND'::text, 'REDUCE'::text, 'HOLD'::text]))),
    CONSTRAINT stage_ladders_pace_check CHECK (COALESCE(((jsonb_typeof(first_pace_range) = 'object'::text) AND ((first_pace_range - ARRAY['fastSecPerKm'::text, 'slowSecPerKm'::text]) = '{}'::jsonb) AND (jsonb_typeof((first_pace_range -> 'fastSecPerKm'::text)) = 'number'::text) AND (jsonb_typeof((first_pace_range -> 'slowSecPerKm'::text)) = 'number'::text) AND (((first_pace_range ->> 'fastSecPerKm'::text))::numeric > (0)::numeric) AND (((first_pace_range ->> 'fastSecPerKm'::text))::numeric <= ((first_pace_range ->> 'slowSecPerKm'::text))::numeric)), false)),
    CONSTRAINT stage_ladders_previous_ladder_self_check CHECK ((previous_ladder_id <> id)),
    CONSTRAINT stage_ladders_profile_goal_check CHECK (((applied_profile_goal IS NULL) OR ((journey_id IS NOT NULL) AND COALESCE(((jsonb_typeof(applied_profile_goal) = 'object'::text) AND (applied_profile_goal ?& ARRAY['axis'::text, 'goal'::text, 'targetDistanceMeters'::text]) AND ((applied_profile_goal - ARRAY['axis'::text, 'goal'::text, 'targetDistanceMeters'::text]) = '{}'::jsonb) AND ((applied_profile_goal ->> 'axis'::text) = axis) AND (((applied_profile_goal -> 'targetDistanceMeters'::text) = 'null'::jsonb) OR ((jsonb_typeof((applied_profile_goal -> 'targetDistanceMeters'::text)) = 'number'::text) AND (((applied_profile_goal ->> 'targetDistanceMeters'::text))::numeric > (0)::numeric))) AND (((applied_profile_goal -> 'goal'::text) = 'null'::jsonb) OR ((jsonb_typeof((applied_profile_goal -> 'goal'::text)) = 'object'::text) AND (((applied_profile_goal -> 'goal'::text) ->> 'axis'::text) = axis) AND (((axis = 'DURATION'::text) AND (((applied_profile_goal -> 'goal'::text) - ARRAY['axis'::text, 'durationMs'::text, 'distanceMeters'::text]) = '{}'::jsonb) AND (jsonb_typeof(((applied_profile_goal -> 'goal'::text) -> 'durationMs'::text)) = 'number'::text) AND ((((applied_profile_goal -> 'goal'::text) ->> 'durationMs'::text))::numeric > (0)::numeric) AND ((NOT ((applied_profile_goal -> 'goal'::text) ? 'distanceMeters'::text)) OR ((jsonb_typeof(((applied_profile_goal -> 'goal'::text) -> 'distanceMeters'::text)) = 'number'::text) AND ((((applied_profile_goal -> 'goal'::text) ->> 'distanceMeters'::text))::numeric > (0)::numeric)))) OR ((axis = 'DISTANCE'::text) AND (((applied_profile_goal -> 'goal'::text) - ARRAY['axis'::text, 'distanceMeters'::text, 'targetTimeMs'::text]) = '{}'::jsonb) AND (jsonb_typeof(((applied_profile_goal -> 'goal'::text) -> 'distanceMeters'::text)) = 'number'::text) AND ((((applied_profile_goal -> 'goal'::text) ->> 'distanceMeters'::text))::numeric > (0)::numeric) AND ((NOT ((applied_profile_goal -> 'goal'::text) ? 'targetTimeMs'::text)) OR ((jsonb_typeof(((applied_profile_goal -> 'goal'::text) -> 'targetTimeMs'::text)) = 'number'::text) AND ((((applied_profile_goal -> 'goal'::text) ->> 'targetTimeMs'::text))::numeric >= (1)::numeric)))))))), false)) OR ((journey_id IS NULL) AND COALESCE(((jsonb_typeof(applied_profile_goal) = 'object'::text) AND (applied_profile_goal ?& ARRAY['axis'::text, 'goal'::text, 'targetDistanceMeters'::text]) AND ((applied_profile_goal - ARRAY['axis'::text, 'goal'::text, 'targetDistanceMeters'::text]) = '{}'::jsonb) AND ((applied_profile_goal ->> 'axis'::text) = axis) AND (((axis = 'RECORD'::text) AND (jsonb_typeof((applied_profile_goal -> 'targetDistanceMeters'::text)) = 'number'::text) AND (((applied_profile_goal ->> 'targetDistanceMeters'::text))::numeric > (0)::numeric)) OR ((axis <> 'RECORD'::text) AND ((applied_profile_goal -> 'targetDistanceMeters'::text) = 'null'::jsonb))) AND (((applied_profile_goal -> 'goal'::text) = 'null'::jsonb) OR ((jsonb_typeof((applied_profile_goal -> 'goal'::text)) = 'object'::text) AND (((applied_profile_goal -> 'goal'::text) ->> 'axis'::text) = axis) AND (((axis = 'DURATION'::text) AND (((applied_profile_goal -> 'goal'::text) - ARRAY['axis'::text, 'durationMs'::text]) = '{}'::jsonb) AND (jsonb_typeof(((applied_profile_goal -> 'goal'::text) -> 'durationMs'::text)) = 'number'::text) AND ((((applied_profile_goal -> 'goal'::text) ->> 'durationMs'::text))::numeric > (0)::numeric)) OR ((axis = 'DISTANCE'::text) AND (((applied_profile_goal -> 'goal'::text) - ARRAY['axis'::text, 'distanceMeters'::text]) = '{}'::jsonb) AND (jsonb_typeof(((applied_profile_goal -> 'goal'::text) -> 'distanceMeters'::text)) = 'number'::text) AND ((((applied_profile_goal -> 'goal'::text) ->> 'distanceMeters'::text))::numeric > (0)::numeric)) OR ((axis = 'RECORD'::text) AND (((applied_profile_goal -> 'goal'::text) - ARRAY['axis'::text, 'distanceMeters'::text, 'targetTimeMs'::text]) = '{}'::jsonb) AND (jsonb_typeof(((applied_profile_goal -> 'goal'::text) -> 'distanceMeters'::text)) = 'number'::text) AND ((((applied_profile_goal -> 'goal'::text) ->> 'distanceMeters'::text))::numeric = ((applied_profile_goal ->> 'targetDistanceMeters'::text))::numeric) AND ((NOT ((applied_profile_goal -> 'goal'::text) ? 'targetTimeMs'::text)) OR (((applied_profile_goal -> 'goal'::text) -> 'targetTimeMs'::text) = 'null'::jsonb) OR ((jsonb_typeof(((applied_profile_goal -> 'goal'::text) -> 'targetTimeMs'::text)) = 'number'::text) AND ((((applied_profile_goal -> 'goal'::text) ->> 'targetTimeMs'::text))::numeric > (0)::numeric)))))))), false)))),
    CONSTRAINT stage_ladders_revision_check CHECK ((revision >= 0)),
    CONSTRAINT stage_ladders_rule_version_check CHECK ((char_length(btrim(rule_version)) > 0)),
    CONSTRAINT stage_ladders_source_kind_check CHECK ((source = ANY (ARRAY['FIRST_ASSESSMENT'::text, 'NEXT_JOURNEY'::text, 'GOAL_CHANGE'::text, 'REASSESSMENT'::text, 'LEGACY_RESET'::text]))),
    CONSTRAINT stage_ladders_source_references_check CHECK ((((source = ANY (ARRAY['FIRST_ASSESSMENT'::text, 'REASSESSMENT'::text])) AND (ladder_reservation_id IS NOT NULL) AND (goal_change_reservation_id IS NULL) AND (profile_change_id IS NULL) AND (basis_measurement_id IS NOT NULL)) OR ((source = 'GOAL_CHANGE'::text) AND (ladder_reservation_id IS NULL) AND (basis_run_id IS NOT NULL) AND (((goal_change_reservation_id IS NOT NULL) AND (profile_change_id IS NULL)) OR ((goal_change_reservation_id IS NULL) AND (profile_change_id IS NOT NULL)))) OR ((source = 'NEXT_JOURNEY'::text) AND (ladder_reservation_id IS NULL) AND (goal_change_reservation_id IS NULL) AND (profile_change_id IS NOT NULL) AND ((basis_run_id IS NOT NULL) OR (basis_measurement_id IS NOT NULL))) OR ((source = 'LEGACY_RESET'::text) AND (ladder_reservation_id IS NULL) AND (goal_change_reservation_id IS NULL) AND (profile_change_id IS NULL) AND (basis_measurement_id IS NOT NULL)))),
    CONSTRAINT stage_ladders_stage_count_check CHECK (((((max_stage_number)::bigint - (first_stage_number)::bigint) >= 0) AND (((max_stage_number)::bigint - (first_stage_number)::bigint) <= 29))),
    CONSTRAINT stage_ladders_start_vdot_check CHECK (((start_vdot > (0)::double precision) AND (start_vdot < 'Infinity'::double precision))),
    CONSTRAINT stage_ladders_target_distance_check CHECK ((((axis = 'RECORD'::text) AND (target_distance_meters IS NOT NULL) AND (target_distance_meters > (0)::double precision) AND (target_distance_meters < 'Infinity'::double precision)) OR ((axis = 'DISTANCE'::text) AND (journey_id IS NOT NULL) AND (target_distance_meters IS NOT NULL) AND ((target_distance_meters >= (100)::double precision) AND (target_distance_meters <= (42195)::double precision))) OR ((axis = 'DISTANCE'::text) AND (journey_id IS NULL) AND (target_distance_meters IS NULL)) OR ((axis = 'DURATION'::text) AND (target_distance_meters IS NULL))))
);


--
-- Name: stage_states; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.stage_states (
    user_id uuid NOT NULL,
    current_stage_number integer NOT NULL,
    reached_at timestamp with time zone NOT NULL,
    axis text NOT NULL,
    maintenance_goal jsonb NOT NULL,
    challenge_goal jsonb,
    target_pace jsonb NOT NULL,
    ladder_id uuid NOT NULL,
    first_stage_number integer NOT NULL,
    first_stage_goal jsonb NOT NULL,
    assessment_id uuid NOT NULL,
    weekly_completed_runs integer NOT NULL,
    belonging_week date NOT NULL,
    revision bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    journey_id uuid,
    journey_kind text,
    CONSTRAINT stage_states_axis_check CHECK ((axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text, 'RECORD'::text, 'WEIGHT'::text]))),
    CONSTRAINT stage_states_belonging_week_check CHECK ((EXTRACT(isodow FROM belonging_week) = (1)::numeric)),
    CONSTRAINT stage_states_current_stage_number_check CHECK ((current_stage_number >= 1)),
    CONSTRAINT stage_states_first_stage_number_check CHECK ((first_stage_number >= 1)),
    CONSTRAINT stage_states_journey_check CHECK (((journey_id IS NULL) = (journey_kind IS NULL))),
    CONSTRAINT stage_states_journey_kind_check CHECK ((journey_kind = ANY (ARRAY['EXTEND'::text, 'REDUCE'::text, 'HOLD'::text]))),
    CONSTRAINT stage_states_revision_check CHECK ((revision >= 0)),
    CONSTRAINT stage_states_stage_number_check CHECK ((current_stage_number >= first_stage_number)),
    CONSTRAINT stage_states_weekly_completed_runs_check CHECK ((weekly_completed_runs >= 0))
);


--
-- Name: streak_best; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.streak_best (
    user_id uuid NOT NULL,
    best_streak integer NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT streak_best_best_streak_check CHECK ((best_streak >= 0))
);


--
-- Name: streak_weeks; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.streak_weeks (
    user_id uuid NOT NULL,
    week_start date NOT NULL,
    weekly_frequency integer NOT NULL,
    completed_count integer NOT NULL,
    success boolean,
    state text NOT NULL,
    zone_id text NOT NULL,
    closes_at timestamp with time zone NOT NULL,
    evaluated_at timestamp with time zone,
    revision bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    change_seq bigint DEFAULT nextval('public.engagement_change_seq'::regclass) NOT NULL,
    CONSTRAINT streak_weeks_completed_count_check CHECK ((completed_count >= 0)),
    CONSTRAINT streak_weeks_revision_check CHECK ((revision >= 0)),
    CONSTRAINT streak_weeks_state_check CHECK ((state = ANY (ARRAY['OPEN'::text, 'EVALUATED'::text, 'FINAL'::text]))),
    CONSTRAINT streak_weeks_success_check CHECK (((state = 'OPEN'::text) OR (success IS NOT NULL))),
    CONSTRAINT streak_weeks_week_start_check CHECK ((EXTRACT(isodow FROM week_start) = (1)::numeric)),
    CONSTRAINT streak_weeks_weekly_frequency_check CHECK (((weekly_frequency >= 1) AND (weekly_frequency <= 7)))
);


--
-- Name: sync_mutations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sync_mutations (
    user_id uuid NOT NULL,
    mutation_id uuid NOT NULL,
    scope text NOT NULL,
    payload_hash text NOT NULL,
    response_status integer NOT NULL,
    response_body jsonb NOT NULL,
    created_at timestamp with time zone NOT NULL,
    CONSTRAINT sync_mutations_payload_hash_check CHECK ((payload_hash ~ '^[0-9a-f]{64}$'::text)),
    CONSTRAINT sync_mutations_response_status_check CHECK (((response_status >= 200) AND (response_status <= 299)))
);


--
-- Name: user_avatars; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_avatars (
    user_id uuid NOT NULL,
    content_type text NOT NULL,
    bytes bytea NOT NULL,
    etag text NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT user_avatars_bytes_check CHECK (((octet_length(bytes) >= 1) AND (octet_length(bytes) <= 524288))),
    CONSTRAINT user_avatars_content_type_check CHECK ((content_type = 'image/jpeg'::text)),
    CONSTRAINT user_avatars_etag_check CHECK ((etag ~ '^[0-9a-f]{16}$'::text))
);


--
-- Name: user_profiles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_profiles (
    user_id uuid NOT NULL,
    experience text,
    axis text,
    target_distance_meters double precision,
    goal jsonb,
    weekly_frequency integer,
    current_weight_kg numeric(6,2),
    birth_year integer,
    default_run_mode text DEFAULT 'PHONE'::text NOT NULL,
    default_phone_position text,
    notification_time time without time zone,
    notification_days smallint[] DEFAULT '{}'::smallint[] NOT NULL,
    revision bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    height_cm numeric(4,1),
    sex text,
    weekly_report_notification_receive boolean DEFAULT true NOT NULL,
    CONSTRAINT user_profiles_axis_check CHECK ((axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text, 'RECORD'::text, 'WEIGHT'::text]))),
    CONSTRAINT user_profiles_birth_year_check CHECK ((birth_year > 0)),
    CONSTRAINT user_profiles_current_weight_kg_check CHECK ((current_weight_kg > (0)::numeric)),
    CONSTRAINT user_profiles_default_phone_position_check CHECK ((default_phone_position = ANY (ARRAY['POCKET'::text, 'ARMBAND'::text, 'HAND'::text]))),
    CONSTRAINT user_profiles_default_run_mode_check CHECK ((default_run_mode = ANY (ARRAY['PHONE'::text, 'PHONE_WATCH'::text, 'WATCH'::text]))),
    CONSTRAINT user_profiles_experience_check CHECK ((experience = ANY (ARRAY['NEW'::text, 'PAST'::text, 'CURRENT'::text]))),
    CONSTRAINT user_profiles_height_cm_check CHECK (((height_cm >= (100)::numeric) AND (height_cm <= (250)::numeric))),
    CONSTRAINT user_profiles_notification_days_check CHECK ((notification_days <@ ARRAY[(1)::smallint, (2)::smallint, (3)::smallint, (4)::smallint, (5)::smallint, (6)::smallint, (7)::smallint])),
    CONSTRAINT user_profiles_revision_check CHECK ((revision >= 0)),
    CONSTRAINT user_profiles_sex_check CHECK ((sex = ANY (ARRAY['MALE'::text, 'FEMALE'::text, 'UNSPECIFIED'::text]))),
    CONSTRAINT user_profiles_target_distance_meters_check CHECK ((target_distance_meters > (0)::double precision)),
    CONSTRAINT user_profiles_weekly_frequency_check CHECK (((weekly_frequency >= 1) AND (weekly_frequency <= 7)))
);


--
-- Name: users; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.users (
    id uuid NOT NULL,
    provider text NOT NULL,
    provider_subject text NOT NULL,
    nickname text NOT NULL,
    created_at timestamp with time zone NOT NULL,
    deletion_requested_at timestamp with time zone,
    status text NOT NULL,
    purge_at timestamp with time zone,
    age_verified_at timestamp with time zone NOT NULL,
    age_verified_on date NOT NULL,
    account_hint text NOT NULL,
    data_reset_at timestamp with time zone,
    nickname_key text GENERATED ALWAYS AS (lower(nickname)) STORED NOT NULL,
    CONSTRAINT users_account_hint_check CHECK ((account_hint ~ '^[0-9a-f]{16}$'::text)),
    CONSTRAINT users_deletion_state_check CHECK ((((status = 'ACTIVE'::text) AND (deletion_requested_at IS NULL) AND (purge_at IS NULL)) OR ((status = 'DELETION_PENDING'::text) AND (deletion_requested_at IS NOT NULL) AND (purge_at IS NOT NULL)))),
    CONSTRAINT users_nickname_charset_check CHECK ((nickname ~ '^[가-힣A-Za-z0-9]{2,12}$'::text)),
    CONSTRAINT users_nickname_check CHECK (((char_length(nickname) >= 2) AND (char_length(nickname) <= 12))),
    CONSTRAINT users_provider_check CHECK ((provider = 'GOOGLE'::text)),
    CONSTRAINT users_status_check CHECK ((status = ANY (ARRAY['ACTIVE'::text, 'DELETION_PENDING'::text])))
);


--
-- Name: weekly_report_requests; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.weekly_report_requests (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    week_start date NOT NULL,
    generation integer NOT NULL,
    status text NOT NULL,
    consent_id uuid,
    consent_text_version text,
    input_summary jsonb,
    prompt_version text NOT NULL,
    input_items_version text NOT NULL,
    validator_version text NOT NULL,
    coach_rules_version text NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone NOT NULL,
    first_sent_at timestamp with time zone,
    last_sent_at timestamp with time zone,
    completed_at timestamp with time zone,
    deadline_at timestamp with time zone NOT NULL,
    latency_ms bigint,
    lease_until timestamp with time zone,
    next_attempt_at timestamp with time zone,
    failure_reason text,
    validation jsonb,
    raw_response text,
    provider_name text NOT NULL,
    provider_model text,
    purged_at timestamp with time zone,
    purge_reason text,
    CONSTRAINT weekly_report_requests_attempts_check CHECK (((attempts >= 0) AND (attempts <= 3))),
    CONSTRAINT weekly_report_requests_completed_check CHECK (((status = ANY (ARRAY['PENDING'::text, 'REQUESTING'::text])) OR (completed_at IS NOT NULL))),
    CONSTRAINT weekly_report_requests_generation_check CHECK (((generation >= 0) AND (generation <= 1))),
    CONSTRAINT weekly_report_requests_latency_ms_check CHECK ((latency_ms >= 0)),
    CONSTRAINT weekly_report_requests_purge_check CHECK (((purged_at IS NULL) = (purge_reason IS NULL))),
    CONSTRAINT weekly_report_requests_purge_reason_check CHECK ((purge_reason = ANY (ARRAY['RETENTION'::text, 'CONSENT_WITHDRAWN'::text]))),
    CONSTRAINT weekly_report_requests_status_check CHECK ((status = ANY (ARRAY['PENDING'::text, 'REQUESTING'::text, 'GENERATED'::text, 'FAILED'::text, 'TIMED_OUT'::text, 'REJECTED'::text, 'NO_CONSENT'::text, 'PAUSED'::text])))
);


--
-- Name: weekly_report_review_links; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.weekly_report_review_links (
    review_item_id uuid NOT NULL,
    request_id uuid NOT NULL
);


--
-- Name: weekly_reports; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.weekly_reports (
    user_id uuid NOT NULL,
    week_start date NOT NULL,
    zone_id text NOT NULL,
    summary jsonb NOT NULL,
    picks jsonb NOT NULL,
    included_run_ids uuid[] NOT NULL,
    ai_status text NOT NULL,
    ai_sections jsonb,
    aggregated_at timestamp with time zone NOT NULL,
    first_generated_at timestamp with time zone NOT NULL,
    regenerated_count integer DEFAULT 0 NOT NULL,
    last_checked_on date,
    notify_state text NOT NULL,
    notified_at timestamp with time zone,
    read_at timestamp with time zone,
    hidden_at timestamp with time zone,
    revision bigint NOT NULL,
    change_seq bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT weekly_reports_ai_sections_check CHECK (((ai_sections IS NULL) OR (jsonb_typeof(ai_sections) = 'object'::text))),
    CONSTRAINT weekly_reports_ai_status_check CHECK ((ai_status = ANY (ARRAY['PENDING'::text, 'REQUESTING'::text, 'GENERATED'::text, 'FAILED'::text, 'TIMED_OUT'::text, 'REJECTED'::text, 'NO_CONSENT'::text, 'PAUSED'::text, 'HIDDEN'::text]))),
    CONSTRAINT weekly_reports_ai_status_sections_check CHECK (((ai_sections IS NULL) = (ai_status <> 'GENERATED'::text))),
    CONSTRAINT weekly_reports_change_seq_check CHECK ((change_seq >= 1)),
    CONSTRAINT weekly_reports_hidden_check CHECK (((ai_status = 'HIDDEN'::text) = (hidden_at IS NOT NULL))),
    CONSTRAINT weekly_reports_notified_check CHECK (((notify_state = 'SENT'::text) = (notified_at IS NOT NULL))),
    CONSTRAINT weekly_reports_notify_state_check CHECK ((notify_state = ANY (ARRAY['WAITING'::text, 'SENT'::text, 'SKIPPED_OFF'::text, 'SKIPPED_LATE'::text, 'SKIPPED_NO_DEVICE'::text]))),
    CONSTRAINT weekly_reports_picks_check CHECK (((jsonb_typeof(picks) = 'array'::text) AND (jsonb_array_length(picks) <= 2))),
    CONSTRAINT weekly_reports_regenerated_count_check CHECK (((regenerated_count >= 0) AND (regenerated_count <= 1))),
    CONSTRAINT weekly_reports_revision_check CHECK ((revision >= 0)),
    CONSTRAINT weekly_reports_summary_check CHECK ((jsonb_typeof(summary) = 'object'::text)),
    CONSTRAINT weekly_reports_week_start_check CHECK ((EXTRACT(isodow FROM week_start) = (1)::numeric))
);


--
-- Name: weekly_run_guides; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.weekly_run_guides (
    user_id uuid NOT NULL,
    week_start date NOT NULL,
    zone_id text NOT NULL,
    weekly_frequency integer NOT NULL,
    axis text NOT NULL,
    slot_kinds text[] NOT NULL,
    recognized_run_ids uuid[] DEFAULT '{}'::uuid[] NOT NULL,
    completed_runs integer GENERATED ALWAYS AS (cardinality(recognized_run_ids)) STORED NOT NULL,
    lower_stage_suggested_at timestamp with time zone,
    created_at timestamp with time zone NOT NULL,
    revision bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    CONSTRAINT weekly_run_guides_axis_check CHECK ((axis = ANY (ARRAY['DURATION'::text, 'DISTANCE'::text, 'RECORD'::text]))),
    CONSTRAINT weekly_run_guides_revision_check CHECK ((revision >= 0)),
    CONSTRAINT weekly_run_guides_runs_check CHECK ((((cardinality(recognized_run_ids) = 0) OR ((array_ndims(recognized_run_ids) = 1) AND (array_lower(recognized_run_ids, 1) = 1))) AND public.stage_recognized_run_ids_are_set(recognized_run_ids))),
    CONSTRAINT weekly_run_guides_slots_check CHECK (((array_ndims(slot_kinds) = 1) AND (array_lower(slot_kinds, 1) = 1) AND (cardinality(slot_kinds) = weekly_frequency) AND (slot_kinds <@ ARRAY['MAINTENANCE'::text, 'CHALLENGE'::text]) AND (array_position(slot_kinds, NULL::text) IS NULL))),
    CONSTRAINT weekly_run_guides_week_start_check CHECK ((EXTRACT(isodow FROM week_start) = (1)::numeric)),
    CONSTRAINT weekly_run_guides_weekly_frequency_check CHECK (((weekly_frequency >= 1) AND (weekly_frequency <= 7))),
    CONSTRAINT weekly_run_guides_zone_id_check CHECK ((char_length(btrim(zone_id)) > 0))
);


--
-- Name: weight_records; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.weight_records (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    measured_at timestamp with time zone NOT NULL,
    measured_at_exact text NOT NULL,
    zone_id text NOT NULL,
    local_date date NOT NULL,
    weight_kg numeric NOT NULL,
    source text NOT NULL,
    entry_point text NOT NULL,
    external_record_id text,
    created_at timestamp with time zone NOT NULL,
    revision bigint DEFAULT 1 NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    change_seq bigint NOT NULL,
    CONSTRAINT weight_records_change_seq_check CHECK ((change_seq > 0)),
    CONSTRAINT weight_records_check CHECK ((((source = 'MANUAL'::text) AND (entry_point = ANY (ARRAY['ONBOARDING'::text, 'GOAL_CHANGE'::text, 'RECORDS'::text, 'PROFILE'::text])) AND (external_record_id IS NULL) AND ((weight_kg * (10)::numeric) = trunc((weight_kg * (10)::numeric)))) OR ((source = 'HEALTH_CONNECT'::text) AND (entry_point = 'HEALTH_CONNECT'::text) AND (external_record_id IS NOT NULL) AND ((length(external_record_id) >= 1) AND (length(external_record_id) <= 256))))),
    CONSTRAINT weight_records_revision_check CHECK ((revision = 1)),
    CONSTRAINT weight_records_source_check CHECK ((source = ANY (ARRAY['MANUAL'::text, 'HEALTH_CONNECT'::text]))),
    CONSTRAINT weight_records_weight_kg_check CHECK (((weight_kg >= (30)::numeric) AND (weight_kg <= (200)::numeric)))
);


--
-- Name: xp_awards; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.xp_awards (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    run_id uuid NOT NULL,
    run_kind text NOT NULL,
    lines jsonb NOT NULL,
    amount integer NOT NULL,
    belonging_week date NOT NULL,
    rule_version text NOT NULL,
    earned_at timestamp with time zone NOT NULL,
    revision bigint DEFAULT 0 NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    change_seq bigint DEFAULT nextval('public.engagement_change_seq'::regclass) NOT NULL,
    CONSTRAINT xp_awards_amount_check CHECK ((amount > 0)),
    CONSTRAINT xp_awards_lines_check CHECK (((jsonb_typeof(lines) = 'array'::text) AND ((jsonb_array_length(lines) >= 1) AND (jsonb_array_length(lines) <= 2)))),
    CONSTRAINT xp_awards_revision_check CHECK ((revision >= 0)),
    CONSTRAINT xp_awards_run_kind_check CHECK ((run_kind = ANY (ARRAY['ASSESSMENT'::text, 'MAINTENANCE'::text, 'CHALLENGE'::text])))
);


--
-- Name: training_records; Type: TABLE; Schema: training; Owner: -
--

CREATE TABLE training.training_records (
    source_ref_key uuid NOT NULL,
    pseudonym_key uuid NOT NULL,
    consent_text_version text NOT NULL,
    consent_agreed_at timestamp with time zone NOT NULL,
    sequence_index integer NOT NULL,
    day_of_week integer NOT NULL,
    start_hour_local integer NOT NULL,
    days_since_previous integer,
    start_conditions jsonb NOT NULL,
    outcome jsonb NOT NULL,
    signals jsonb NOT NULL,
    recommendation jsonb,
    environment jsonb NOT NULL,
    next_run jsonb,
    supplemented_at jsonb NOT NULL,
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    expires_at timestamp with time zone NOT NULL
);


--
-- Name: pseudonym_journey_links; Type: TABLE; Schema: training_link; Owner: -
--

CREATE TABLE training_link.pseudonym_journey_links (
    pseudonym_link_id uuid NOT NULL,
    journey_id uuid NOT NULL,
    journey_ref_key uuid NOT NULL,
    created_at timestamp with time zone NOT NULL
);


--
-- Name: pseudonym_links; Type: TABLE; Schema: training_link; Owner: -
--

CREATE TABLE training_link.pseudonym_links (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    training_consent_id uuid NOT NULL,
    pseudonym_key uuid NOT NULL,
    created_at timestamp with time zone NOT NULL,
    revoked_at timestamp with time zone,
    purge_due_at timestamp with time zone
);


--
-- Name: pseudonym_run_links; Type: TABLE; Schema: training_link; Owner: -
--

CREATE TABLE training_link.pseudonym_run_links (
    run_id uuid NOT NULL,
    pseudonym_link_id uuid NOT NULL,
    source_ref_key uuid NOT NULL,
    run_started_at timestamp with time zone NOT NULL,
    start_revision bigint DEFAULT 0 NOT NULL,
    tracking_revision bigint DEFAULT 0 NOT NULL,
    report_revision bigint DEFAULT 0 NOT NULL,
    judgement_revision bigint DEFAULT 0 NOT NULL
);


--
-- Name: training_jobs; Type: TABLE; Schema: training_link; Owner: -
--

CREATE TABLE training_link.training_jobs (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    run_id uuid NOT NULL,
    reason text DEFAULT 'RUN_SECTION_APPLIED'::text NOT NULL,
    enqueued_at timestamp with time zone NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    last_error text
);


--
-- Name: admin_audit_log admin_audit_log_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.admin_audit_log
    ADD CONSTRAINT admin_audit_log_pkey PRIMARY KEY (id);


--
-- Name: admin_qa_runs admin_qa_runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.admin_qa_runs
    ADD CONSTRAINT admin_qa_runs_pkey PRIMARY KEY (run_id);


--
-- Name: auth_challenges auth_challenges_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.auth_challenges
    ADD CONSTRAINT auth_challenges_pkey PRIMARY KEY (id);


--
-- Name: auth_sessions auth_sessions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.auth_sessions
    ADD CONSTRAINT auth_sessions_pkey PRIMARY KEY (id);


--
-- Name: auth_sessions auth_sessions_refresh_token_hash_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.auth_sessions
    ADD CONSTRAINT auth_sessions_refresh_token_hash_key UNIQUE (refresh_token_hash);


--
-- Name: change_log change_log_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.change_log
    ADD CONSTRAINT change_log_pkey PRIMARY KEY (user_id, change_seq);


--
-- Name: check_ins check_ins_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.check_ins
    ADD CONSTRAINT check_ins_pkey PRIMARY KEY (run_id);


--
-- Name: consent_documents consent_documents_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.consent_documents
    ADD CONSTRAINT consent_documents_pkey PRIMARY KEY (kind, text_version);


--
-- Name: consent_records consent_records_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.consent_records
    ADD CONSTRAINT consent_records_pkey PRIMARY KEY (id);


--
-- Name: deletion_challenges deletion_challenges_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.deletion_challenges
    ADD CONSTRAINT deletion_challenges_pkey PRIMARY KEY (id);


--
-- Name: deletion_challenges deletion_challenges_token_hash_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.deletion_challenges
    ADD CONSTRAINT deletion_challenges_token_hash_key UNIQUE (token_hash);


--
-- Name: distance_milestone_changes distance_milestone_changes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestone_changes
    ADD CONSTRAINT distance_milestone_changes_pkey PRIMARY KEY (user_id, change_seq);


--
-- Name: distance_milestone_streams distance_milestone_streams_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestone_streams
    ADD CONSTRAINT distance_milestone_streams_pkey PRIMARY KEY (user_id);


--
-- Name: distance_milestones distance_milestones_id_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestones
    ADD CONSTRAINT distance_milestones_id_user_id_key UNIQUE (id, user_id);


--
-- Name: distance_milestones distance_milestones_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestones
    ADD CONSTRAINT distance_milestones_pkey PRIMARY KEY (id);


--
-- Name: distance_milestones distance_milestones_user_id_target_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestones
    ADD CONSTRAINT distance_milestones_user_id_target_key_key UNIQUE (user_id, target_key);


--
-- Name: feedback_reactions feedback_reactions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_reactions
    ADD CONSTRAINT feedback_reactions_pkey PRIMARY KEY (run_id);


--
-- Name: feedback_requests feedback_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_requests
    ADD CONSTRAINT feedback_requests_pkey PRIMARY KEY (id);


--
-- Name: feedback_requests feedback_requests_run_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_requests
    ADD CONSTRAINT feedback_requests_run_id_key UNIQUE (run_id);


--
-- Name: feedback_results feedback_results_change_seq_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_results
    ADD CONSTRAINT feedback_results_change_seq_key UNIQUE (user_id, change_seq);


--
-- Name: feedback_results feedback_results_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_results
    ADD CONSTRAINT feedback_results_pkey PRIMARY KEY (run_id);


--
-- Name: feedback_review_history feedback_review_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_review_history
    ADD CONSTRAINT feedback_review_history_pkey PRIMARY KEY (id);


--
-- Name: feedback_review_items feedback_review_items_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_review_items
    ADD CONSTRAINT feedback_review_items_pkey PRIMARY KEY (id);


--
-- Name: feedback_review_links feedback_review_links_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_review_links
    ADD CONSTRAINT feedback_review_links_pkey PRIMARY KEY (review_item_id, request_id);


--
-- Name: feedback_review_samples feedback_review_samples_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_review_samples
    ADD CONSTRAINT feedback_review_samples_pkey PRIMARY KEY (id);


--
-- Name: feedback_settings_history feedback_settings_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_settings_history
    ADD CONSTRAINT feedback_settings_history_pkey PRIMARY KEY (id);


--
-- Name: feedback_settings feedback_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_settings
    ADD CONSTRAINT feedback_settings_pkey PRIMARY KEY (singleton);


--
-- Name: flyway_schema_history flyway_schema_history_pk; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.flyway_schema_history
    ADD CONSTRAINT flyway_schema_history_pk PRIMARY KEY (installed_rank);


--
-- Name: goal_change_reservations goal_change_reservations_id_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.goal_change_reservations
    ADD CONSTRAINT goal_change_reservations_id_user_id_key UNIQUE (id, user_id);


--
-- Name: goal_change_reservations goal_change_reservations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.goal_change_reservations
    ADD CONSTRAINT goal_change_reservations_pkey PRIMARY KEY (id);


--
-- Name: journeys journeys_id_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.journeys
    ADD CONSTRAINT journeys_id_user_id_key UNIQUE (id, user_id);


--
-- Name: journeys journeys_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.journeys
    ADD CONSTRAINT journeys_pkey PRIMARY KEY (id);


--
-- Name: ladder_replacement_history ladder_replacement_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ladder_replacement_history
    ADD CONSTRAINT ladder_replacement_history_pkey PRIMARY KEY (id);


--
-- Name: ladder_reservations ladder_reservations_id_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ladder_reservations
    ADD CONSTRAINT ladder_reservations_id_user_id_key UNIQUE (id, user_id);


--
-- Name: ladder_reservations ladder_reservations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ladder_reservations
    ADD CONSTRAINT ladder_reservations_pkey PRIMARY KEY (id);


--
-- Name: measurement_results measurement_results_id_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.measurement_results
    ADD CONSTRAINT measurement_results_id_user_id_key UNIQUE (id, user_id);


--
-- Name: measurement_results measurement_results_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.measurement_results
    ADD CONSTRAINT measurement_results_pkey PRIMARY KEY (id);


--
-- Name: measurement_results measurement_results_run_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.measurement_results
    ADD CONSTRAINT measurement_results_run_id_key UNIQUE (run_id);


--
-- Name: nickname_migration_v52_backup nickname_migration_v52_backup_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.nickname_migration_v52_backup
    ADD CONSTRAINT nickname_migration_v52_backup_pkey PRIMARY KEY (user_id);


--
-- Name: notification_settings notification_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_settings
    ADD CONSTRAINT notification_settings_pkey PRIMARY KEY (user_id);


--
-- Name: onboarding_progress onboarding_progress_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.onboarding_progress
    ADD CONSTRAINT onboarding_progress_pkey PRIMARY KEY (user_id);


--
-- Name: operator_sessions operator_sessions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.operator_sessions
    ADD CONSTRAINT operator_sessions_pkey PRIMARY KEY (id);


--
-- Name: push_devices push_devices_fcm_token_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.push_devices
    ADD CONSTRAINT push_devices_fcm_token_key UNIQUE (fcm_token);


--
-- Name: push_devices push_devices_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.push_devices
    ADD CONSTRAINT push_devices_pkey PRIMARY KEY (user_id, device_id);


--
-- Name: reminder_logs reminder_logs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reminder_logs
    ADD CONSTRAINT reminder_logs_pkey PRIMARY KEY (user_id, device_id, local_date, fired_at);


--
-- Name: run_calorie_estimates run_calorie_estimates_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.run_calorie_estimates
    ADD CONSTRAINT run_calorie_estimates_pkey PRIMARY KEY (run_id);


--
-- Name: run_fixed_time_distance_measurements run_fixed_time_distance_measurements_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.run_fixed_time_distance_measurements
    ADD CONSTRAINT run_fixed_time_distance_measurements_pkey PRIMARY KEY (run_id);


--
-- Name: run_target_distance_measurements run_target_distance_measurements_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.run_target_distance_measurements
    ADD CONSTRAINT run_target_distance_measurements_pkey PRIMARY KEY (run_id);


--
-- Name: runs runs_id_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.runs
    ADD CONSTRAINT runs_id_user_id_key UNIQUE (id, user_id);


--
-- Name: runs runs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.runs
    ADD CONSTRAINT runs_pkey PRIMARY KEY (id);


--
-- Name: stage_ladders stage_ladders_id_user_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_ladders
    ADD CONSTRAINT stage_ladders_id_user_id_key UNIQUE (id, user_id);


--
-- Name: stage_ladders stage_ladders_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_ladders
    ADD CONSTRAINT stage_ladders_pkey PRIMARY KEY (id);


--
-- Name: stage_states stage_states_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_states
    ADD CONSTRAINT stage_states_pkey PRIMARY KEY (user_id);


--
-- Name: streak_best streak_best_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.streak_best
    ADD CONSTRAINT streak_best_pkey PRIMARY KEY (user_id);


--
-- Name: streak_weeks streak_weeks_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.streak_weeks
    ADD CONSTRAINT streak_weeks_pkey PRIMARY KEY (user_id, week_start);


--
-- Name: sync_mutations sync_mutations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sync_mutations
    ADD CONSTRAINT sync_mutations_pkey PRIMARY KEY (user_id, mutation_id);


--
-- Name: user_avatars user_avatars_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_avatars
    ADD CONSTRAINT user_avatars_pkey PRIMARY KEY (user_id);


--
-- Name: user_profiles user_profiles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_profiles
    ADD CONSTRAINT user_profiles_pkey PRIMARY KEY (user_id);


--
-- Name: users users_nickname_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_nickname_key_key UNIQUE (nickname_key);


--
-- Name: users users_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);


--
-- Name: users users_provider_subject_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_provider_subject_key UNIQUE (provider, provider_subject);


--
-- Name: weekly_report_requests weekly_report_requests_generation_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_report_requests
    ADD CONSTRAINT weekly_report_requests_generation_key UNIQUE (user_id, week_start, generation);


--
-- Name: weekly_report_requests weekly_report_requests_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_report_requests
    ADD CONSTRAINT weekly_report_requests_pkey PRIMARY KEY (id);


--
-- Name: weekly_report_review_links weekly_report_review_links_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_report_review_links
    ADD CONSTRAINT weekly_report_review_links_pkey PRIMARY KEY (review_item_id, request_id);


--
-- Name: weekly_reports weekly_reports_change_seq_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_reports
    ADD CONSTRAINT weekly_reports_change_seq_key UNIQUE (user_id, change_seq);


--
-- Name: weekly_reports weekly_reports_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_reports
    ADD CONSTRAINT weekly_reports_pkey PRIMARY KEY (user_id, week_start);


--
-- Name: weekly_run_guides weekly_run_guides_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_run_guides
    ADD CONSTRAINT weekly_run_guides_pkey PRIMARY KEY (user_id, week_start);


--
-- Name: weight_records weight_records_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weight_records
    ADD CONSTRAINT weight_records_pkey PRIMARY KEY (id);


--
-- Name: weight_records weight_records_user_id_change_seq_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weight_records
    ADD CONSTRAINT weight_records_user_id_change_seq_key UNIQUE (user_id, change_seq);


--
-- Name: weight_records weight_records_user_id_source_external_record_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weight_records
    ADD CONSTRAINT weight_records_user_id_source_external_record_id_key UNIQUE (user_id, source, external_record_id);


--
-- Name: xp_awards xp_awards_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.xp_awards
    ADD CONSTRAINT xp_awards_pkey PRIMARY KEY (id);


--
-- Name: xp_awards xp_awards_user_run_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.xp_awards
    ADD CONSTRAINT xp_awards_user_run_key UNIQUE (user_id, run_id);


--
-- Name: training_records training_records_pkey; Type: CONSTRAINT; Schema: training; Owner: -
--

ALTER TABLE ONLY training.training_records
    ADD CONSTRAINT training_records_pkey PRIMARY KEY (source_ref_key);


--
-- Name: pseudonym_journey_links pseudonym_journey_links_journey_ref_key_key; Type: CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.pseudonym_journey_links
    ADD CONSTRAINT pseudonym_journey_links_journey_ref_key_key UNIQUE (journey_ref_key);


--
-- Name: pseudonym_journey_links pseudonym_journey_links_pkey; Type: CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.pseudonym_journey_links
    ADD CONSTRAINT pseudonym_journey_links_pkey PRIMARY KEY (pseudonym_link_id, journey_id);


--
-- Name: pseudonym_links pseudonym_links_pkey; Type: CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.pseudonym_links
    ADD CONSTRAINT pseudonym_links_pkey PRIMARY KEY (id);


--
-- Name: pseudonym_links pseudonym_links_pseudonym_key_key; Type: CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.pseudonym_links
    ADD CONSTRAINT pseudonym_links_pseudonym_key_key UNIQUE (pseudonym_key);


--
-- Name: pseudonym_links pseudonym_links_training_consent_id_key; Type: CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.pseudonym_links
    ADD CONSTRAINT pseudonym_links_training_consent_id_key UNIQUE (training_consent_id);


--
-- Name: pseudonym_run_links pseudonym_run_links_pkey; Type: CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.pseudonym_run_links
    ADD CONSTRAINT pseudonym_run_links_pkey PRIMARY KEY (run_id);


--
-- Name: pseudonym_run_links pseudonym_run_links_source_ref_key_key; Type: CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.pseudonym_run_links
    ADD CONSTRAINT pseudonym_run_links_source_ref_key_key UNIQUE (source_ref_key);


--
-- Name: training_jobs training_jobs_pkey; Type: CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.training_jobs
    ADD CONSTRAINT training_jobs_pkey PRIMARY KEY (id);


--
-- Name: training_jobs training_jobs_run_id_key; Type: CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.training_jobs
    ADD CONSTRAINT training_jobs_run_id_key UNIQUE (run_id);


--
-- Name: admin_audit_log_occurred_at_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX admin_audit_log_occurred_at_idx ON public.admin_audit_log USING btree (occurred_at DESC);


--
-- Name: admin_audit_log_operator_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX admin_audit_log_operator_idx ON public.admin_audit_log USING btree (operator_subject_hash, occurred_at DESC);


--
-- Name: admin_audit_log_target_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX admin_audit_log_target_idx ON public.admin_audit_log USING btree (target_user_id, occurred_at DESC);


--
-- Name: auth_challenges_expires_at_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX auth_challenges_expires_at_idx ON public.auth_challenges USING btree (expires_at);


--
-- Name: auth_sessions_family_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX auth_sessions_family_id_idx ON public.auth_sessions USING btree (family_id);


--
-- Name: auth_sessions_user_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX auth_sessions_user_id_idx ON public.auth_sessions USING btree (user_id);


--
-- Name: change_log_entity_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX change_log_entity_idx ON public.change_log USING btree (user_id, entity_type, entity_id, revision);


--
-- Name: consent_records_active_key; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX consent_records_active_key ON public.consent_records USING btree (user_id, kind, text_version) WHERE (withdrawn_at IS NULL);


--
-- Name: consent_records_user_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX consent_records_user_id_idx ON public.consent_records USING btree (user_id, kind, agreed_at);


--
-- Name: deletion_challenges_user_id_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX deletion_challenges_user_id_idx ON public.deletion_challenges USING btree (user_id);


--
-- Name: distance_milestones_user_change_seq_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX distance_milestones_user_change_seq_idx ON public.distance_milestones USING btree (user_id, change_seq);


--
-- Name: feedback_requests_queue_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX feedback_requests_queue_idx ON public.feedback_requests USING btree (next_attempt_at, created_at) WHERE (status = ANY (ARRAY['PENDING'::text, 'REQUESTING'::text]));


--
-- Name: feedback_requests_unpurged_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX feedback_requests_unpurged_idx ON public.feedback_requests USING btree (created_at) WHERE (purged_at IS NULL);


--
-- Name: feedback_requests_user_created_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX feedback_requests_user_created_idx ON public.feedback_requests USING btree (user_id, created_at);


--
-- Name: feedback_review_history_item_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX feedback_review_history_item_idx ON public.feedback_review_history USING btree (review_item_id, judged_at);


--
-- Name: flyway_schema_history_s_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX flyway_schema_history_s_idx ON public.flyway_schema_history USING btree (success);


--
-- Name: goal_change_reservations_pending_key; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX goal_change_reservations_pending_key ON public.goal_change_reservations USING btree (user_id, field) WHERE (status = 'PENDING'::text);


--
-- Name: goal_change_reservations_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX goal_change_reservations_user_idx ON public.goal_change_reservations USING btree (user_id, changed_at);


--
-- Name: journeys_user_active_key; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX journeys_user_active_key ON public.journeys USING btree (user_id) WHERE (ended_at IS NULL);


--
-- Name: journeys_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX journeys_user_idx ON public.journeys USING btree (user_id, started_at);


--
-- Name: ladder_replacement_history_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ladder_replacement_history_user_idx ON public.ladder_replacement_history USING btree (user_id, applied_at);


--
-- Name: ladder_reservations_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ladder_reservations_user_idx ON public.ladder_reservations USING btree (user_id);


--
-- Name: measurement_results_user_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX measurement_results_user_idx ON public.measurement_results USING btree (user_id, measured_at);


--
-- Name: operator_sessions_subject_hash_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX operator_sessions_subject_hash_idx ON public.operator_sessions USING btree (subject_hash);


--
-- Name: reminder_logs_local_date_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX reminder_logs_local_date_idx ON public.reminder_logs USING btree (local_date);


--
-- Name: runs_open_started_at_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX runs_open_started_at_idx ON public.runs USING btree (started_at) WHERE ((ended_at IS NULL) AND (expired_at IS NULL));


--
-- Name: runs_user_belonging_week_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX runs_user_belonging_week_idx ON public.runs USING btree (user_id, belonging_week);


--
-- Name: runs_user_completed_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX runs_user_completed_idx ON public.runs USING btree (user_id, completed, belonging_week) WHERE (ended_at IS NOT NULL);


--
-- Name: runs_user_ended_at_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX runs_user_ended_at_idx ON public.runs USING btree (user_id, ended_at);


--
-- Name: runs_user_started_at_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX runs_user_started_at_idx ON public.runs USING btree (user_id, started_at);


--
-- Name: stage_ladders_journey_id_key; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX stage_ladders_journey_id_key ON public.stage_ladders USING btree (journey_id) WHERE (journey_id IS NOT NULL);


--
-- Name: stage_ladders_user_applied_at_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX stage_ladders_user_applied_at_idx ON public.stage_ladders USING btree (user_id, applied_at);


--
-- Name: streak_weeks_user_change_seq_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX streak_weeks_user_change_seq_idx ON public.streak_weeks USING btree (user_id, change_seq);


--
-- Name: weekly_report_requests_queue_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX weekly_report_requests_queue_idx ON public.weekly_report_requests USING btree (next_attempt_at, created_at) WHERE (status = ANY (ARRAY['PENDING'::text, 'REQUESTING'::text]));


--
-- Name: weekly_report_requests_unpurged_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX weekly_report_requests_unpurged_idx ON public.weekly_report_requests USING btree (created_at) WHERE (purged_at IS NULL);


--
-- Name: weekly_report_review_links_request_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX weekly_report_review_links_request_idx ON public.weekly_report_review_links USING btree (request_id);


--
-- Name: weekly_reports_notify_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX weekly_reports_notify_idx ON public.weekly_reports USING btree (first_generated_at) WHERE (notify_state = 'WAITING'::text);


--
-- Name: xp_awards_user_change_seq_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX xp_awards_user_change_seq_idx ON public.xp_awards USING btree (user_id, change_seq);


--
-- Name: training_records_expires_at_idx; Type: INDEX; Schema: training; Owner: -
--

CREATE INDEX training_records_expires_at_idx ON training.training_records USING btree (expires_at);


--
-- Name: training_records_pseudonym_key_idx; Type: INDEX; Schema: training; Owner: -
--

CREATE INDEX training_records_pseudonym_key_idx ON training.training_records USING btree (pseudonym_key);


--
-- Name: pseudonym_links_user_id_idx; Type: INDEX; Schema: training_link; Owner: -
--

CREATE INDEX pseudonym_links_user_id_idx ON training_link.pseudonym_links USING btree (user_id);


--
-- Name: pseudonym_run_links_pseudonym_link_id_run_started_at_run_id_idx; Type: INDEX; Schema: training_link; Owner: -
--

CREATE INDEX pseudonym_run_links_pseudonym_link_id_run_started_at_run_id_idx ON training_link.pseudonym_run_links USING btree (pseudonym_link_id, run_started_at, run_id);


--
-- Name: feedback_requests feedback_requests_delete_review_items; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER feedback_requests_delete_review_items BEFORE DELETE ON public.feedback_requests FOR EACH ROW EXECUTE FUNCTION public.feedback_delete_review_items_of_request();


--
-- Name: ladder_replacement_history ladder_replacement_history_append_only; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER ladder_replacement_history_append_only BEFORE UPDATE ON public.ladder_replacement_history FOR EACH ROW EXECUTE FUNCTION public.ladder_replacement_history_forbid_update();


--
-- Name: weekly_report_requests weekly_report_requests_delete_review_items; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER weekly_report_requests_delete_review_items BEFORE DELETE ON public.weekly_report_requests FOR EACH ROW EXECUTE FUNCTION public.weekly_report_delete_review_items_of_request();


--
-- Name: admin_qa_runs admin_qa_runs_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.admin_qa_runs
    ADD CONSTRAINT admin_qa_runs_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.runs(id) ON DELETE CASCADE;


--
-- Name: auth_sessions auth_sessions_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.auth_sessions
    ADD CONSTRAINT auth_sessions_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: change_log change_log_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.change_log
    ADD CONSTRAINT change_log_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: check_ins check_ins_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.check_ins
    ADD CONSTRAINT check_ins_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.runs(id) ON DELETE CASCADE;


--
-- Name: consent_records consent_records_document_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.consent_records
    ADD CONSTRAINT consent_records_document_fkey FOREIGN KEY (kind, text_version) REFERENCES public.consent_documents(kind, text_version);


--
-- Name: consent_records consent_records_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.consent_records
    ADD CONSTRAINT consent_records_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: deletion_challenges deletion_challenges_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.deletion_challenges
    ADD CONSTRAINT deletion_challenges_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: distance_milestone_changes distance_milestone_changes_milestone_id_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestone_changes
    ADD CONSTRAINT distance_milestone_changes_milestone_id_user_id_fkey FOREIGN KEY (milestone_id, user_id) REFERENCES public.distance_milestones(id, user_id) ON DELETE CASCADE;


--
-- Name: distance_milestone_changes distance_milestone_changes_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestone_changes
    ADD CONSTRAINT distance_milestone_changes_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: distance_milestone_streams distance_milestone_streams_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestone_streams
    ADD CONSTRAINT distance_milestone_streams_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: distance_milestones distance_milestones_run_id_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestones
    ADD CONSTRAINT distance_milestones_run_id_user_id_fkey FOREIGN KEY (run_id, user_id) REFERENCES public.runs(id, user_id) ON DELETE CASCADE;


--
-- Name: distance_milestones distance_milestones_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.distance_milestones
    ADD CONSTRAINT distance_milestones_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: feedback_reactions feedback_reactions_run_id_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_reactions
    ADD CONSTRAINT feedback_reactions_run_id_user_id_fkey FOREIGN KEY (run_id, user_id) REFERENCES public.runs(id, user_id) ON DELETE CASCADE;


--
-- Name: feedback_requests feedback_requests_run_id_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_requests
    ADD CONSTRAINT feedback_requests_run_id_user_id_fkey FOREIGN KEY (run_id, user_id) REFERENCES public.runs(id, user_id) ON DELETE CASCADE;


--
-- Name: feedback_results feedback_results_run_id_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_results
    ADD CONSTRAINT feedback_results_run_id_user_id_fkey FOREIGN KEY (run_id, user_id) REFERENCES public.runs(id, user_id) ON DELETE CASCADE;


--
-- Name: feedback_review_history feedback_review_history_review_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_review_history
    ADD CONSTRAINT feedback_review_history_review_item_id_fkey FOREIGN KEY (review_item_id) REFERENCES public.feedback_review_items(id) ON DELETE CASCADE;


--
-- Name: feedback_review_items feedback_review_items_sample_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_review_items
    ADD CONSTRAINT feedback_review_items_sample_id_fkey FOREIGN KEY (sample_id) REFERENCES public.feedback_review_samples(id) ON DELETE CASCADE;


--
-- Name: feedback_review_links feedback_review_links_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_review_links
    ADD CONSTRAINT feedback_review_links_request_id_fkey FOREIGN KEY (request_id) REFERENCES public.feedback_requests(id) ON DELETE CASCADE;


--
-- Name: feedback_review_links feedback_review_links_review_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.feedback_review_links
    ADD CONSTRAINT feedback_review_links_review_item_id_fkey FOREIGN KEY (review_item_id) REFERENCES public.feedback_review_items(id) ON DELETE CASCADE;


--
-- Name: goal_change_reservations goal_change_reservations_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.goal_change_reservations
    ADD CONSTRAINT goal_change_reservations_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: journeys journeys_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.journeys
    ADD CONSTRAINT journeys_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: ladder_replacement_history ladder_replacement_history_goal_change_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ladder_replacement_history
    ADD CONSTRAINT ladder_replacement_history_goal_change_fkey FOREIGN KEY (goal_change_reservation_id, user_id) REFERENCES public.goal_change_reservations(id, user_id);


--
-- Name: ladder_replacement_history ladder_replacement_history_reference_measurement_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ladder_replacement_history
    ADD CONSTRAINT ladder_replacement_history_reference_measurement_fkey FOREIGN KEY (reference_measurement_id, user_id) REFERENCES public.measurement_results(id, user_id);


--
-- Name: ladder_replacement_history ladder_replacement_history_reference_run_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ladder_replacement_history
    ADD CONSTRAINT ladder_replacement_history_reference_run_fkey FOREIGN KEY (reference_run_id, user_id) REFERENCES public.runs(id, user_id);


--
-- Name: ladder_replacement_history ladder_replacement_history_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ladder_replacement_history
    ADD CONSTRAINT ladder_replacement_history_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: ladder_reservations ladder_reservations_measurement_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ladder_reservations
    ADD CONSTRAINT ladder_reservations_measurement_fkey FOREIGN KEY (measurement_id, user_id) REFERENCES public.measurement_results(id, user_id) ON DELETE CASCADE;


--
-- Name: ladder_reservations ladder_reservations_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ladder_reservations
    ADD CONSTRAINT ladder_reservations_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: measurement_results measurement_results_run_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.measurement_results
    ADD CONSTRAINT measurement_results_run_fkey FOREIGN KEY (run_id, user_id) REFERENCES public.runs(id, user_id) ON DELETE CASCADE;


--
-- Name: measurement_results measurement_results_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.measurement_results
    ADD CONSTRAINT measurement_results_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: nickname_migration_v52_backup nickname_migration_v52_backup_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.nickname_migration_v52_backup
    ADD CONSTRAINT nickname_migration_v52_backup_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: notification_settings notification_settings_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_settings
    ADD CONSTRAINT notification_settings_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: onboarding_progress onboarding_progress_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.onboarding_progress
    ADD CONSTRAINT onboarding_progress_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: push_devices push_devices_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.push_devices
    ADD CONSTRAINT push_devices_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: reminder_logs reminder_logs_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reminder_logs
    ADD CONSTRAINT reminder_logs_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: run_calorie_estimates run_calorie_estimates_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.run_calorie_estimates
    ADD CONSTRAINT run_calorie_estimates_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.runs(id) ON DELETE CASCADE;


--
-- Name: run_fixed_time_distance_measurements run_fixed_time_distance_measurements_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.run_fixed_time_distance_measurements
    ADD CONSTRAINT run_fixed_time_distance_measurements_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.runs(id) ON DELETE CASCADE;


--
-- Name: run_target_distance_measurements run_target_distance_measurements_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.run_target_distance_measurements
    ADD CONSTRAINT run_target_distance_measurements_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.runs(id) ON DELETE CASCADE;


--
-- Name: runs runs_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.runs
    ADD CONSTRAINT runs_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: stage_ladders stage_ladders_basis_measurement_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_ladders
    ADD CONSTRAINT stage_ladders_basis_measurement_fkey FOREIGN KEY (basis_measurement_id, user_id) REFERENCES public.measurement_results(id, user_id);


--
-- Name: stage_ladders stage_ladders_basis_run_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_ladders
    ADD CONSTRAINT stage_ladders_basis_run_fkey FOREIGN KEY (basis_run_id, user_id) REFERENCES public.runs(id, user_id);


--
-- Name: stage_ladders stage_ladders_goal_change_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_ladders
    ADD CONSTRAINT stage_ladders_goal_change_fkey FOREIGN KEY (goal_change_reservation_id, user_id) REFERENCES public.goal_change_reservations(id, user_id);


--
-- Name: stage_ladders stage_ladders_previous_ladder_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_ladders
    ADD CONSTRAINT stage_ladders_previous_ladder_fkey FOREIGN KEY (previous_ladder_id, user_id) REFERENCES public.stage_ladders(id, user_id);


--
-- Name: stage_ladders stage_ladders_reservation_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_ladders
    ADD CONSTRAINT stage_ladders_reservation_fkey FOREIGN KEY (ladder_reservation_id, user_id) REFERENCES public.ladder_reservations(id, user_id);


--
-- Name: stage_ladders stage_ladders_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_ladders
    ADD CONSTRAINT stage_ladders_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: stage_states stage_states_assessment_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_states
    ADD CONSTRAINT stage_states_assessment_fkey FOREIGN KEY (assessment_id, user_id) REFERENCES public.measurement_results(id, user_id);


--
-- Name: stage_states stage_states_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stage_states
    ADD CONSTRAINT stage_states_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: streak_best streak_best_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.streak_best
    ADD CONSTRAINT streak_best_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: streak_weeks streak_weeks_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.streak_weeks
    ADD CONSTRAINT streak_weeks_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: sync_mutations sync_mutations_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sync_mutations
    ADD CONSTRAINT sync_mutations_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: user_avatars user_avatars_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_avatars
    ADD CONSTRAINT user_avatars_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: user_profiles user_profiles_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_profiles
    ADD CONSTRAINT user_profiles_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: weekly_report_requests weekly_report_requests_user_id_week_start_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_report_requests
    ADD CONSTRAINT weekly_report_requests_user_id_week_start_fkey FOREIGN KEY (user_id, week_start) REFERENCES public.weekly_reports(user_id, week_start) ON DELETE CASCADE;


--
-- Name: weekly_report_review_links weekly_report_review_links_request_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_report_review_links
    ADD CONSTRAINT weekly_report_review_links_request_id_fkey FOREIGN KEY (request_id) REFERENCES public.weekly_report_requests(id) ON DELETE CASCADE;


--
-- Name: weekly_report_review_links weekly_report_review_links_review_item_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_report_review_links
    ADD CONSTRAINT weekly_report_review_links_review_item_id_fkey FOREIGN KEY (review_item_id) REFERENCES public.feedback_review_items(id) ON DELETE CASCADE;


--
-- Name: weekly_reports weekly_reports_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_reports
    ADD CONSTRAINT weekly_reports_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: weekly_run_guides weekly_run_guides_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weekly_run_guides
    ADD CONSTRAINT weekly_run_guides_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: weight_records weight_records_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.weight_records
    ADD CONSTRAINT weight_records_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: xp_awards xp_awards_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.xp_awards
    ADD CONSTRAINT xp_awards_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;


--
-- Name: pseudonym_journey_links pseudonym_journey_links_pseudonym_link_id_fkey; Type: FK CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.pseudonym_journey_links
    ADD CONSTRAINT pseudonym_journey_links_pseudonym_link_id_fkey FOREIGN KEY (pseudonym_link_id) REFERENCES training_link.pseudonym_links(id) ON DELETE CASCADE;


--
-- Name: pseudonym_run_links pseudonym_run_links_pseudonym_link_id_fkey; Type: FK CONSTRAINT; Schema: training_link; Owner: -
--

ALTER TABLE ONLY training_link.pseudonym_run_links
    ADD CONSTRAINT pseudonym_run_links_pseudonym_link_id_fkey FOREIGN KEY (pseudonym_link_id) REFERENCES training_link.pseudonym_links(id) ON DELETE CASCADE;


--
-- PostgreSQL database dump complete
--

\unrestrict R771Inaesjxqy29IOyVUwPaZEekDfix86LulbhL4rpSW0zrFYTjDe7LBpphQ6NG


-- 2부: 기준 데이터(flyway_schema_history, consent_documents, feedback_settings, feedback_settings_history)
-- 사용자·러닝 기록 등 개인정보가 담긴 테이블의 데이터는 넣지 않았다.
--
-- PostgreSQL database dump
--

\restrict jWim4dJf57S5sT5c5CQnaIiRaKz488bSR2giN9JPVKm5eH94yjQcxBgWcDVSKdd

-- Dumped from database version 16.15 (Debian 16.15-1.pgdg13+2)
-- Dumped by pg_dump version 16.15 (Debian 16.15-1.pgdg13+2)

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Data for Name: consent_documents; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.consent_documents (kind, text_version, effective_at, required_for_signup, body) FROM stdin;
AI_FEEDBACK	1.0.0	2026-10-19 09:00:00+09	t	[필수] AI 피드백을 위한 건강 정보 외부 전송 동의\n\n러닝 기록을 바탕으로 AI 코치 피드백을 만들기 위해 아래 정보를 외부 AI 서비스로 보냅니다. 이 정보에는 건강에 관한 민감정보가 들어 있습니다.\n\n- 처리 목적: 달리기가 끝난 뒤 AI 코치 피드백 문장 생성\n- 보내는 항목: 달린 시간·거리·페이스·구간 기록, 케이던스, 심박수, 체크인(통증 여부·피로도), 체감 강도, 스테이지 목표와 판정 결과\n- 보내지 않는 항목: 위치 좌표·경로, 이름·닉네임, 연락처, 계정 식별자, 날짜\n- 받는 곳: 서비스가 계약한 외부 AI 모델 제공자\n- 보관 기간: 외부 제공자는 응답을 만든 뒤 보관하지 않도록 요청합니다. 서비스에 저장한 피드백은 계정 삭제 요청 후 30일이 지나면 파기합니다.\n- 거부할 권리: 동의를 거부할 수 있습니다. 이 동의는 가입에 필요하므로 거부하면 가입이 완료되지 않습니다. 가입 뒤에는 설정에서 언제든 철회할 수 있고, 철회하면 그 뒤 시작한 달리기는 AI 피드백에 쓰지 않습니다.
TRAINING	1.0.0	2026-10-19 09:00:00+09	f	[선택] 개인화 학습 활용을 위한 민감정보 처리 동의\n\n내 달리기에 맞춘 추천을 만들기 위해 건강에 관한 민감정보를 학습에 활용합니다. 다른 개인정보 처리 동의와 별개이며, 동의하지 않아도 가입과 앱 사용에 제한이 없습니다.\n\n- 처리 목적: 개인화된 스테이지 추천과 코치 피드백 품질 개선을 위한 학습\n- 처리 항목: 달린 시간·거리·페이스·구간 기록, 케이던스, 심박수, 체크인(통증 여부·피로도), 체감 강도, 측정·스테이지 결과\n- 처리하지 않는 항목: 위치 좌표·경로, 이름·닉네임, 연락처\n- 보관 기간: 동의를 철회하거나 계정 삭제를 요청하면 그 뒤로는 새로 학습에 쓰지 않고, 학습용으로 따로 보관한 데이터는 보관 정책에 따라 파기합니다.\n- 거부할 권리: 동의를 거부할 수 있으며 거부해도 불이익은 없습니다. 설정에서 언제든 철회하거나 다시 동의할 수 있습니다.
AI_FEEDBACK	1.1.0	2026-10-19 09:00:00+09	t	[필수] AI 피드백을 위한 건강 정보 외부 전송 동의\n\n러닝 기록을 바탕으로 AI 코치 피드백을 만들기 위해 아래 정보를 외부 AI 서비스로 보냅니다. 이 정보에는 건강에 관한 민감정보가 들어 있습니다.\n\n- 처리 목적: 달리기가 끝난 뒤 AI 코치 피드백 문장 생성\n- 보내는 항목: 달리기 종류, 스테이지 단계와 목표(시간·거리·기록·목표 페이스 범위), 달린 시간·거리·1km 구간 페이스, 케이던스, 목표 범위 안 시간 비율과 판정 결과, 체감 강도, 체크인(통증 여부·통증 부위·피로도), 피로 신호, 러닝 경험, 워치 심박에서 계산한 심박 변화·과강도 시간, 인터벌 기록(구간 달성률·통과 여부·계획 구간 수·끝낸 구간 수·완료 여부), 다음 달리기 코칭 기준(고칠 점과 그 근거 숫자·추천 종류)\n- 보내지 않는 항목: 위치 좌표·경로, 이름·닉네임, 연락처, 계정 식별자, 날짜\n- 받는 곳: 서비스가 계약한 외부 AI 모델 제공자\n- 보관 기간: 외부 제공자는 응답을 만든 뒤 보관하지 않도록 요청합니다. 서비스에 저장한 피드백은 계정 삭제 요청 후 30일이 지나면 파기합니다.\n- 거부할 권리: 동의를 거부할 수 있습니다. 이 동의는 가입에 필요하므로 거부하면 가입이 완료되지 않습니다. 가입 뒤에는 설정에서 언제든 철회할 수 있고, 철회하면 그 뒤 시작한 달리기는 AI 피드백에 쓰지 않습니다.
\.


--
-- Data for Name: feedback_settings; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.feedback_settings (singleton, generation_enabled, changed_at, changed_by, reason, weekly_generation_enabled) FROM stdin;
t	t	2026-10-22 09:00:00+09	migration	\N	t
\.


--
-- Data for Name: feedback_settings_history; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.feedback_settings_history (id, generation_enabled, changed_at, changed_by, reason, target) FROM stdin;
\.


--
-- Data for Name: flyway_schema_history; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.flyway_schema_history (installed_rank, version, description, type, script, checksum, installed_by, installed_on, execution_time, success) FROM stdin;
1	1	foundation accounts	SQL	V1__foundation_accounts.sql	-313827483	learnrun	2026-10-22 11:43:16.327486	93	t
2	2	foundation runs	SQL	V2__foundation_runs.sql	-21127648	learnrun	2026-10-22 11:43:16.491477	46	t
3	3	foundation stage	SQL	V3__foundation_stage.sql	-1442724117	learnrun	2026-10-22 11:43:16.564196	82	t
4	4	contract 1 1 0	SQL	V4__contract_1_1_0.sql	908682004	learnrun	2026-10-22 11:43:16.676585	22	t
5	5	consent documents seed	SQL	V5__consent_documents_seed.sql	-499221358	learnrun	2026-10-22 11:43:16.715607	4	t
6	10	auth challenges	SQL	V10__auth_challenges.sql	938937450	learnrun	2026-10-22 11:43:16.731859	24	t
7	20	run supplemented groups	SQL	V20__run_supplemented_groups.sql	2074769721	learnrun	2026-10-22 11:43:16.76783	5	t
8	21	onboarding progress	SQL	V21__onboarding_progress.sql	68990891	learnrun	2026-10-22 11:43:16.783178	11	t
9	22	create stage ladders	SQL	V22__create_stage_ladders.sql	260092992	learnrun	2026-10-22 11:43:16.803029	25	t
10	23	create weekly run guides	SQL	V23__create_weekly_run_guides.sql	308802328	learnrun	2026-10-22 11:43:16.839943	12	t
11	24	feedback	SQL	V24__feedback.sql	-1401664426	learnrun	2026-10-22 17:30:57.041857	302	t
12	25	stage profile goal basis	SQL	V25__stage_profile_goal_basis.sql	-1259176861	learnrun	2026-10-22 17:30:57.52111	37	t
13	26	run supplemented heart rate	SQL	V26__run_supplemented_heart_rate.sql	-461118661	learnrun	2026-10-26 02:22:09.700475	35	t
14	27	engagement	SQL	V27__engagement.sql	-1654265556	learnrun	2026-10-26 12:16:01.284472	103	t
15	28	run expired at	SQL	V28__run_expired_at.sql	-1561091863	learnrun	2026-10-26 14:08:26.799335	42	t
16	29	friends	SQL	V29__friends.sql	-857963830	learnrun	2026-10-26 15:28:26.510078	156	t
17	30	distance milestones	SQL	V30__distance_milestones.sql	-987130024	learnrun	2026-10-27 10:00:35.920459	50	t
18	31	weight records	SQL	V31__weight_records.sql	1425175594	learnrun	2026-10-27 16:08:40.34562	83	t
19	32	training schemas	SQL	V32__training_schemas.sql	-554724904	learnrun	2026-10-27 16:28:39.375322	124	t
20	33	admin console	SQL	V33__admin_console.sql	-1149997637	learnrun	2026-10-27 16:28:39.598753	57	t
21	34	push devices	SQL	V34__push_devices.sql	1277431202	learnrun	2026-10-27 17:35:10.725326	33	t
22	35	feedback review snapshot	SQL	V35__feedback_review_snapshot.sql	1647254069	learnrun	2026-10-27 19:58:54.829266	52	t
23	36	ai feedback consent 1 1 0	SQL	V36__ai_feedback_consent_1_1_0.sql	-824416363	learnrun	2026-10-28 12:15:55.478788	20	t
24	37	run supplemented cadence	SQL	V37__run_supplemented_cadence.sql	1501836759	learnrun	2026-10-29 07:41:07.327075	32	t
25	38	admin audit view activity	SQL	V38__admin_audit_view_activity.sql	-2037835760	learnrun	2026-10-29 14:42:12.433411	22	t
26	39	account data reset	SQL	V39__account_data_reset.sql	1702094385	learnrun	2026-10-30 13:50:23.304857	36	t
27	40	profile height sex	SQL	V40__profile_height_sex.sql	1319908752	learnrun	2026-11-02 16:27:13.416502	28	t
28	41	weekly frequency 1 7	SQL	V41__weekly_frequency_1_7.sql	819601361	learnrun	2026-11-03 18:00:28.80199	33	t
29	42	ai report	SQL	V42__ai_report.sql	268865454	learnrun	2026-11-05 16:38:03.328442	172	t
30	43	remove interval running	SQL	V43__remove_interval_running.sql	58202809	learnrun	2026-11-05 21:34:08.727437	334	t
31	44	remove auto pause	SQL	V44__remove_auto_pause.sql	293851170	learnrun	2026-11-06 09:46:46.437073	47	t
32	45	contract 1 6 0 journey	SQL	V45__contract_1_6_0_journey.sql	-1256804421	learnrun	2026-11-06 22:32:08.428267	85	t
33	46	stage ladders journey	SQL	V46__stage_ladders_journey.sql	1478315573	learnrun	2026-11-09 10:56:36.566943	62	t
34	47	training journey links	SQL	V47__training_journey_links.sql	-1925408354	learnrun	2026-11-09 10:56:36.710866	21	t
35	48	recommendation reason	SQL	V48__recommendation_reason.sql	1949292435	learnrun	2026-11-09 12:18:06.895127	29	t
36	49	feedback placement	SQL	V49__feedback_placement.sql	1525368552	learnrun	2026-11-10 12:29:14.229054	17	t
37	50	admin push actions	SQL	V50__admin_push_actions.sql	1964853820	learnrun	2026-11-13 13:23:46.915338	24	t
38	51	drop friends	SQL	V51__drop_friends.sql	1731194483	learnrun	2026-11-13 16:42:36.750352	41	t
39	52	nickname rules	SQL	V52__nickname_rules.sql	-1345111524	learnrun	2026-11-14 19:50:51.261491	85	t
40	53	weight entry point profile	SQL	V53__weight_entry_point_profile.sql	548461421	learnrun	2026-11-14 19:50:51.406217	9	t
41	54	user avatars	SQL	V54__user_avatars.sql	1781299436	learnrun	2026-11-14 19:50:51.440991	22	t
42	55	admin qa runs	SQL	V55__admin_qa_runs.sql	1585685407	learnrun	2026-11-16 11:25:01.267981	73	t
43	56	admin qa first assessment	SQL	V56__admin_qa_first_assessment.sql	-1488342999	learnrun	2026-11-16 12:37:10.163417	22	t
44	57	remove run answer	SQL	V57__remove_run_answer.sql	319033967	learnrun	2026-11-16 15:52:44.693913	35	t
45	58	drop profile watch connected	SQL	V58__drop_profile_watch_connected.sql	1085406535	learnrun	2026-11-16 15:52:44.765535	5	t
46	59	remove headwind segments	SQL	V59__remove_headwind_segments.sql	-46128568	learnrun	2026-11-16 15:52:44.783061	73	t
47	60	duration cap 240	SQL	V60__duration_cap_240.sql	1746786175	learnrun	2026-11-16 21:30:47.079163	33	t
\.


--
-- PostgreSQL database dump complete
--

\unrestrict jWim4dJf57S5sT5c5CQnaIiRaKz488bSR2giN9JPVKm5eH94yjQcxBgWcDVSKdd

