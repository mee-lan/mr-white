CREATE TABLE whiteboard.write_budgets (
    scope text NOT NULL CHECK (scope IN ('user', 'board')),
    subject_id uuid NOT NULL,
    tokens double precision NOT NULL CHECK (tokens >= 0),
    updated_at timestamptz NOT NULL,
    PRIMARY KEY (scope, subject_id)
);
