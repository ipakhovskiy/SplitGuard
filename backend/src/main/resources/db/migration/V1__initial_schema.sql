CREATE TABLE users (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    login         text NOT NULL UNIQUE CHECK (login ~ '^[a-z0-9._-]+$'),
    password_hash text NOT NULL CHECK (password_hash <> ''),
    role          text NOT NULL CHECK (role IN ('PM', 'ANALYST'))
);

CREATE TABLE experiment (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    experiment_key  text NOT NULL UNIQUE CHECK (experiment_key ~ '[^[:space:]]'),
    author_id       bigint NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    title           text NOT NULL CHECK (title ~ '[^[:space:]]'),
    status          text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'IN_REVIEW', 'RUNNING', 'COMPLETED')),
    hypothesis      text,
    variant_a       text,
    variant_b       text,
    traffic_b_pct   numeric NOT NULL DEFAULT 50 CHECK (traffic_b_pct > 0 AND traffic_b_pct < 100),
    purchase_window interval CHECK (purchase_window > interval '0'),
    baseline_pct    numeric CHECK (baseline_pct > 0 AND baseline_pct < 100),
    mde_pp          numeric CHECK (mde_pp > 0),
    alpha           numeric CHECK (alpha > 0 AND alpha < 1),
    power           numeric CHECK (power > 0 AND power < 1),
    target_n_a      integer CHECK (target_n_a > 0),
    target_n_b      integer CHECK (target_n_b > 0),

    CHECK (baseline_pct + mde_pp <= 100),
    CHECK (status = 'DRAFT' OR (
        ROW(hypothesis, variant_a, variant_b, purchase_window, baseline_pct,
            mde_pp, alpha, power, target_n_a, target_n_b) IS NOT NULL
        AND hypothesis ~ '[^[:space:]]'
        AND variant_a ~ '[^[:space:]]'
        AND variant_b ~ '[^[:space:]]'
    ))
);

CREATE TABLE plan_review (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    experiment_id bigint NOT NULL REFERENCES experiment (id) ON DELETE RESTRICT,
    actor_id      bigint NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    action        text NOT NULL CHECK (action IN ('SUBMITTED', 'RETURNED', 'APPROVED')),
    comment       text CHECK (comment ~ '[^[:space:]]'),
    acted_at      timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CHECK (action <> 'RETURNED' OR comment IS NOT NULL)
);

CREATE INDEX ix_plan_review_history ON plan_review (experiment_id, acted_at DESC, id DESC);
CREATE UNIQUE INDEX uq_plan_review_approved ON plan_review (experiment_id) WHERE action = 'APPROVED';

CREATE TABLE assignment (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    experiment_id bigint NOT NULL REFERENCES experiment (id) ON DELETE RESTRICT,
    subject_key   text NOT NULL CHECK (subject_key ~ '[^[:space:]]'),
    variant       text NOT NULL CHECK (variant IN ('A', 'B')),
    assigned_at   timestamptz NOT NULL,

    CONSTRAINT uq_assignment_subject UNIQUE (experiment_id, subject_key)
);

CREATE INDEX ix_assignment_group_time ON assignment (experiment_id, variant, assigned_at DESC);

CREATE TABLE purchase_event (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    assignment_id bigint NOT NULL REFERENCES assignment (id) ON DELETE RESTRICT,
    purchased_at  timestamptz NOT NULL,
    received_at   timestamptz NOT NULL
);

CREATE INDEX ix_purchase_event_assignment ON purchase_event (assignment_id);

CREATE TABLE result_snapshot (
    experiment_id  bigint PRIMARY KEY REFERENCES experiment (id) ON DELETE RESTRICT,
    calculated_at  timestamptz NOT NULL,
    assigned_a     bigint NOT NULL,
    assigned_b     bigint NOT NULL,
    buyers_a       bigint NOT NULL CHECK (buyers_a BETWEEN 0 AND assigned_a),
    buyers_b       bigint NOT NULL CHECK (buyers_b BETWEEN 0 AND assigned_b),
    srm_chi2       double precision NOT NULL CHECK (srm_chi2 >= 0 AND srm_chi2 < 'Infinity'::float8),
    srm_p_value    double precision NOT NULL CHECK (srm_p_value BETWEEN 0 AND 1),
    diff_pp        double precision CHECK (diff_pp BETWEEN -100 AND 100),
    ci_low_pp      double precision,
    ci_high_pp     double precision,
    effect_p_value double precision CHECK (effect_p_value BETWEEN 0 AND 1),
    verdict        text NOT NULL,

    CHECK (assigned_a > 0 OR assigned_b > 0),
    CHECK (ci_low_pp > '-Infinity'::float8 AND ci_low_pp <= ci_high_pp AND ci_high_pp < 'Infinity'::float8),
    CHECK (
        (verdict IN ('GROWTH', 'DECLINE', 'NOT_PROVEN') AND assigned_a > 0 AND assigned_b > 0
            AND ROW(diff_pp, ci_low_pp, ci_high_pp, effect_p_value) IS NOT NULL)
        OR (verdict = 'INVALID_SRM' AND ROW(diff_pp, ci_low_pp, ci_high_pp, effect_p_value) IS NULL)
    )
);

CREATE TABLE decision (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    experiment_id  bigint NOT NULL REFERENCES result_snapshot (experiment_id) ON DELETE RESTRICT,
    state          text NOT NULL CHECK (state IN ('PENDING', 'REJECTED', 'CONFIRMED', 'CLOSED_SRM')),
    choice         text CHECK (choice IN ('KEEP_A', 'RECOMMEND_B')),
    proposed_by    bigint REFERENCES users (id) ON DELETE RESTRICT,
    proposed_at    timestamptz,
    reviewed_by    bigint REFERENCES users (id) ON DELETE RESTRICT,
    reviewed_at    timestamptz,
    review_comment text CHECK (review_comment ~ '[^[:space:]]'),

    CHECK (reviewed_at >= proposed_at),
    CHECK (num_nonnulls(choice, proposed_by, proposed_at) =
        CASE WHEN state = 'CLOSED_SRM' THEN 0 ELSE 3 END),
    CHECK (num_nonnulls(reviewed_by, reviewed_at, review_comment) =
        CASE WHEN state = 'PENDING' THEN 0 ELSE 3 END)
);

CREATE INDEX ix_decision_history ON decision (experiment_id, id DESC);
CREATE UNIQUE INDEX uq_decision_active_or_final ON decision (experiment_id)
    WHERE state IN ('PENDING', 'CONFIRMED', 'CLOSED_SRM');
