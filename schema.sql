-- Setup Extensions & Schema Objects (Admin / Postgres User)
-- Note: Run this script after creating the standbase database
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

CREATE TABLE IF NOT EXISTS users (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username     TEXT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS entries (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id      UUID NOT NULL REFERENCES users(id),
    entry_date   DATE NOT NULL,
    day_type     TEXT CHECK (day_type IN ('PTO', 'PLANNING', 'SUPPORT', 'MISSED')),
    content      TEXT,
    word_count   INTEGER GENERATED ALWAYS AS (
        CASE WHEN content IS NULL OR trim(content) = '' THEN 0
        ELSE array_length(regexp_split_to_array(trim(content), '\s+'), 1)
        END
    ) STORED,
    search_vector TSVECTOR,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, entry_date)
);

CREATE UNIQUE INDEX IF NOT EXISTS users_username_lower_idx ON users (LOWER(username));

CREATE INDEX IF NOT EXISTS entries_user_date_idx ON entries (user_id, entry_date DESC);
CREATE INDEX IF NOT EXISTS entries_search_vector_idx ON entries USING GIN (search_vector);

CREATE TABLE IF NOT EXISTS todos (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    entry_date  DATE NOT NULL,
    content     TEXT NOT NULL,
    completed   BOOLEAN NOT NULL DEFAULT FALSE,
    cancelled   BOOLEAN NOT NULL DEFAULT FALSE,
    position    INTEGER NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    parent_id   UUID REFERENCES todos(id) ON DELETE CASCADE  -- NULL for top-level todos
);

-- Adds parent_id to databases created before child todos existed
ALTER TABLE todos
    ADD COLUMN IF NOT EXISTS parent_id UUID REFERENCES todos(id) ON DELETE CASCADE;

CREATE INDEX IF NOT EXISTS todos_user_date_idx ON todos (user_id, entry_date, position ASC);
CREATE INDEX IF NOT EXISTS todos_parent_idx ON todos (parent_id);

CREATE TABLE IF NOT EXISTS credit_days (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    entry_date    DATE NOT NULL,
    month_total   NUMERIC(10,2) CHECK (month_total >= 0),  -- NULL if nothing logged
    did_not_work  BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (user_id, entry_date)
);

CREATE OR REPLACE FUNCTION entries_search_vector_update() RETURNS TRIGGER AS $$
BEGIN
    NEW.search_vector := to_tsvector('english', COALESCE(NEW.content, ''));
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS entries_search_vector_trigger ON entries;
CREATE TRIGGER entries_search_vector_trigger
    BEFORE INSERT OR UPDATE ON entries
    FOR EACH ROW EXECUTE FUNCTION entries_search_vector_update();

-- 2. Create the App User Role First
CREATE USER standbase_app WITH PASSWORD 'your_secure_password_here';

-- 3. Define Future Default Permissions
ALTER DEFAULT PRIVILEGES IN SCHEMA public 
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO standbase_app;

-- 4. Assign Database and Schema Level Entry
GRANT CONNECT ON DATABASE standbase TO standbase_app;
GRANT USAGE ON SCHEMA public TO standbase_app;

-- 5. Hard-Lock Security (Explicitly prevent app user from changing schema structures)
REVOKE CREATE ON SCHEMA public FROM standbase_app;

-- 6. Apply Catch-All Rights to Currently Existing Objects
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO standbase_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO standbase_app;