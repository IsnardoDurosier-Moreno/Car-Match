-- V8: user data (Stage 7 item 2; owner, 2027-01-01 and 2027-01-02; PROGRESS.md decisions).
--
--   * users: minimal personal data. A random public UUID, an email that is unique ignoring case, a display name,
--     the BCrypt hash of the password (never the password) and the creation time.
--   * preference_profiles: a user's saved requests, several per user, each with a name unique for that user
--     (ignoring case). One column per single value of UserPreferences, under the engine's names; each set and the
--     importance ratings in a child table. No child rows = no choice made (Java's null set). A version number for
--     optimistic locking (item 4) and the time of the last change.
--   * saved_vehicles: the catalogue configurations a user saved, once each. A saved configuration can't be deleted
--     from the catalogue (RESTRICT).
--   * Deleting a user deletes their profiles, the profiles' child rows and their saved vehicles (CASCADE).
--
-- The database refuses whatever one row can show is wrong: allowed values (the Java enums), ranges, a minimum above
-- its maximum. Rules across rows stay in Java (UserPreferences.build(), decision 2026-12-27): not every importance
-- rated 0; the primary use case is not also a secondary one. Catalogue tables are not touched. The app role
-- (carmatch_app) gets SELECT, INSERT, UPDATE, DELETE on the new tables through V5's default privileges.

-- 1. Users.
CREATE TABLE users (
    id              SERIAL PRIMARY KEY,
    public_id       UUID NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    email           TEXT NOT NULL
                    CONSTRAINT users_email_format CHECK (length(email) <= 254
                                                         AND email ~ '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$'),
    display_name    TEXT NOT NULL
                    CONSTRAINT users_display_name CHECK (btrim(display_name) <> '' AND display_name = btrim(display_name)
                                                         AND length(display_name) <= 100
                                                         AND display_name !~ '[\r\n]'),
    password_hash   TEXT NOT NULL
                    CONSTRAINT users_password_hash_bcrypt CHECK (password_hash ~ '^\$2[aby]\$[0-9]{2}\$[./A-Za-z0-9]{53}$'),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Unique ignoring case: Ann@Example.com and ann@example.com are one address. The address is kept as typed.
CREATE UNIQUE INDEX users_email_unique ON users (lower(email));

COMMENT ON TABLE users IS 'People who can sign in. Minimal personal data (owner, 2027-01-01).';
COMMENT ON COLUMN users.id IS 'Internal, for joins only; public_id is what leaves the database.';
COMMENT ON COLUMN users.password_hash IS 'BCrypt hash ($2a$, $2b$ or $2y$, cost, salt and hash; 60 characters).';

-- 2. Preference profiles: the single values.
CREATE TABLE preference_profiles (
    id                       SERIAL PRIMARY KEY,
    public_id                UUID NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    user_id                  INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name                     TEXT NOT NULL
                             CONSTRAINT preference_profiles_name CHECK (btrim(name) <> '' AND name = btrim(name)
                                                                        AND length(name) <= 100 AND name !~ '[\r\n]'),
    version                  INTEGER NOT NULL DEFAULT 1 CONSTRAINT preference_profiles_version CHECK (version >= 1),
    created_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ NOT NULL DEFAULT now(),

    budget_max               DECIMAL(12, 2) NOT NULL CONSTRAINT preference_profiles_budget_max CHECK (budget_max > 0),
    required_budget_min      DECIMAL(12, 2)
                             CONSTRAINT preference_profiles_required_budget_min
                             CHECK (required_budget_min >= 0 AND required_budget_min <= budget_max),
    preferred_budget_min     DECIMAL(12, 2)
                             CONSTRAINT preference_profiles_preferred_budget_min
                             CHECK (preferred_budget_min >= 0 AND preferred_budget_min <= budget_max),
    min_passengers           INTEGER NOT NULL DEFAULT 2
                             CONSTRAINT preference_profiles_min_passengers CHECK (min_passengers >= 1),
    condition                VARCHAR(10) NOT NULL DEFAULT 'EITHER'
                             CONSTRAINT preference_profiles_condition CHECK (condition IN ('NEW', 'USED', 'EITHER')),
    required_min_mpg         INTEGER CONSTRAINT preference_profiles_required_min_mpg CHECK (required_min_mpg > 0),
    preferred_min_mpg        INTEGER CONSTRAINT preference_profiles_preferred_min_mpg CHECK (preferred_min_mpg > 0),
    required_min_horsepower  INTEGER CONSTRAINT preference_profiles_required_min_hp CHECK (required_min_horsepower > 0),
    required_max_horsepower  INTEGER CONSTRAINT preference_profiles_required_max_hp CHECK (required_max_horsepower > 0),
    preferred_min_horsepower INTEGER CONSTRAINT preference_profiles_preferred_min_hp CHECK (preferred_min_horsepower > 0),
    preferred_max_horsepower INTEGER CONSTRAINT preference_profiles_preferred_max_hp CHECK (preferred_max_horsepower > 0),
    primary_use_case         VARCHAR(20) NOT NULL
                             CONSTRAINT preference_profiles_primary_use_case
                             CHECK (primary_use_case IN ('DAILY_DRIVING', 'PROJECT', 'RACE', 'TRACK', 'SHOW_CAR',
                                                         'TOWING', 'STORAGE', 'HAULING')),

    -- A CHECK with a NULL operand passes, so a range is checked only when both ends are given.
    CONSTRAINT preference_profiles_required_horsepower_range
        CHECK (required_min_horsepower <= required_max_horsepower),
    CONSTRAINT preference_profiles_preferred_horsepower_range
        CHECK (preferred_min_horsepower <= preferred_max_horsepower)
);
CREATE UNIQUE INDEX preference_profiles_name_unique ON preference_profiles (user_id, lower(name));

COMMENT ON TABLE preference_profiles IS
    'A user''s saved request (UserPreferences): single values here, sets and importance ratings in profile_* tables.';
COMMENT ON COLUMN preference_profiles.version IS
    'Optimistic locking (Stage 7 item 4): a save names the version it started from and adds 1.';
COMMENT ON COLUMN preference_profiles.updated_at IS 'Set on every change by the profile_touched trigger.';

-- updated_at follows every change of the row, whoever makes it.
CREATE FUNCTION preference_profile_touched() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END
$$;
CREATE TRIGGER profile_touched BEFORE UPDATE ON preference_profiles
    FOR EACH ROW EXECUTE FUNCTION preference_profile_touched();

-- 3. Preference profiles: the sets and the importance ratings. The primary key refuses a value given twice.
CREATE TABLE profile_vehicle_types (
    profile_id  INTEGER NOT NULL REFERENCES preference_profiles(id) ON DELETE CASCADE,
    body_style  VARCHAR(20) NOT NULL
                CONSTRAINT profile_vehicle_types_body_style
                CHECK (body_style IN ('SEDAN', 'HATCHBACK', 'COUPE', 'CONVERTIBLE', 'WAGON', 'SUV', 'CROSSOVER',
                                      'TRUCK', 'VAN', 'MINIVAN')),
    PRIMARY KEY (profile_id, body_style)
);

CREATE TABLE profile_drivetrains (
    profile_id  INTEGER NOT NULL REFERENCES preference_profiles(id) ON DELETE CASCADE,
    kind        VARCHAR(10) NOT NULL CONSTRAINT profile_drivetrains_kind CHECK (kind IN ('REQUIRED', 'PREFERRED')),
    drivetrain  VARCHAR(10) NOT NULL
                CONSTRAINT profile_drivetrains_drivetrain CHECK (drivetrain IN ('FWD', 'RWD', 'AWD', 'FOUR_WD')),
    PRIMARY KEY (profile_id, kind, drivetrain)
);

CREATE TABLE profile_transmissions (
    profile_id    INTEGER NOT NULL REFERENCES preference_profiles(id) ON DELETE CASCADE,
    kind          VARCHAR(10) NOT NULL CONSTRAINT profile_transmissions_kind CHECK (kind IN ('REQUIRED', 'PREFERRED')),
    transmission  VARCHAR(10) NOT NULL
                  CONSTRAINT profile_transmissions_transmission
                  CHECK (transmission IN ('MANUAL', 'AUTOMATIC', 'CVT', 'DCT')),
    PRIMARY KEY (profile_id, kind, transmission)
);

CREATE TABLE profile_secondary_use_cases (
    profile_id  INTEGER NOT NULL REFERENCES preference_profiles(id) ON DELETE CASCADE,
    use_case    VARCHAR(20) NOT NULL
                CONSTRAINT profile_secondary_use_cases_use_case
                CHECK (use_case IN ('DAILY_DRIVING', 'PROJECT', 'RACE', 'TRACK', 'SHOW_CAR', 'TOWING', 'STORAGE',
                                    'HAULING')),
    PRIMARY KEY (profile_id, use_case)
);

CREATE TABLE profile_importance (
    profile_id  INTEGER NOT NULL REFERENCES preference_profiles(id) ON DELETE CASCADE,
    criterion   VARCHAR(30) NOT NULL
                CONSTRAINT profile_importance_criterion
                CHECK (criterion IN ('BUDGET', 'FUEL_ECONOMY', 'PERFORMANCE', 'DRIVETRAIN_TRANSMISSION', 'USE_CASE',
                                     'RELIABILITY', 'AFTERMARKET')),
    rating      INTEGER NOT NULL CONSTRAINT profile_importance_rating CHECK (rating BETWEEN 0 AND 10),
    PRIMARY KEY (profile_id, criterion)
);

COMMENT ON TABLE profile_importance IS
    'The ratings the user gave (0-10); a criterion without a row keeps its default (ScoringWeights).';

-- 4. Saved vehicles: a catalogue configuration a user saved, once each.
CREATE TABLE saved_vehicles (
    user_id           INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    configuration_id  INTEGER NOT NULL REFERENCES configurations(id) ON DELETE RESTRICT,
    saved_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, configuration_id)
);
-- "Who saved this configuration?": the check before a catalogue change, and RESTRICT's own lookup.
CREATE INDEX idx_saved_vehicles_configuration ON saved_vehicles(configuration_id);

COMMENT ON TABLE saved_vehicles IS
    'Cars a user saved. A saved configuration can''t be deleted from the catalogue (owner, 2027-01-01: RESTRICT).';
