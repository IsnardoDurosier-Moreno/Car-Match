-- V7: the consistency check is split in two (owner, 2026-12-30 and 2026-12-31; PROGRESS.md). Stage 5, item 17.
--
--   * published_score_problems(): only real problems, scores a shopper could see that are wrong or unsupported (a
--     score that doesn't match its assessment, a score with no assessment outside the demo, a published assessment
--     that is no longer valid, or one no longer APPROVED). PublishAssessmentMain check fails (exit 1) on any.
--     Same name and columns as V4; the "approved but not published here" rows move out.
--   * assessments_waiting_to_publish(): approved assessments that a covered configuration doesn't show yet (never
--     published there, or an older approved score still showing). The shopper sees "not assessed" or the earlier
--     approved score, nothing wrong, so the check lists these and still passes. If the assessment can't be published
--     as it stands (the catalogue changed after the approval), the reason says why: it needs a revision or a
--     withdrawal (owner, 2026-12-31: listed as waiting, with the reason).
--
-- Nothing else changes; no table changes.

-- 1. The problems (V4's body without its last query).
CREATE OR REPLACE FUNCTION published_score_problems()
    RETURNS TABLE (public_id TEXT, dimension TEXT, problem TEXT)
LANGUAGE plpgsql STABLE AS $$
DECLARE
    kind TEXT := (SELECT ci.kind FROM catalogue_info ci);
    row_data RECORD;
    p TEXT;
BEGIN
    FOR row_data IN
        SELECT c.id AS configuration_id, c.public_id AS pid, d.dim, d.score, d.source_id
        FROM configurations c
        JOIN car_specs cs ON cs.configuration_id = c.id
        CROSS JOIN LATERAL (VALUES ('RELIABILITY', cs.reliability_score, cs.reliability_assessment_id),
                                   ('AFTERMARKET', cs.aftermarket_support, cs.aftermarket_assessment_id))
                           AS d(dim, score, source_id)
        ORDER BY c.public_id COLLATE "C", d.dim DESC
    LOOP
        IF row_data.source_id IS NULL THEN
            IF row_data.score IS NOT NULL AND kind IS DISTINCT FROM 'DEMO' THEN
                RETURN QUERY SELECT row_data.pid::TEXT, row_data.dim::TEXT,
                    format('score %s has no assessment', row_data.score);
            END IF;
        ELSE
            RETURN QUERY
                SELECT row_data.pid::TEXT, row_data.dim::TEXT, x.msg
                FROM assessments a
                CROSS JOIN LATERAL (VALUES
                    (CASE WHEN a.status <> 'APPROVED'
                          THEN format('assessment %s is %s', a.id, a.status) END),
                    (CASE WHEN a.dimension <> row_data.dim
                          THEN format('assessment %s is %s', a.id, a.dimension) END),
                    (CASE WHEN a.final_score IS DISTINCT FROM row_data.score
                          THEN format('score %s, but assessment %s says %s', row_data.score, a.id, a.final_score) END),
                    (CASE WHEN NOT EXISTS (SELECT 1 FROM assessment_configurations ac
                                           WHERE ac.assessment_id = a.id
                                             AND ac.configuration_id = row_data.configuration_id)
                          THEN format('assessment %s does not cover it', a.id) END)) AS x(msg)
                WHERE a.id = row_data.source_id AND x.msg IS NOT NULL;
            -- Stale: the catalogue changed after the approval (an engine, a code, a year).
            FOR p IN SELECT assessment_problems(row_data.source_id) LOOP
                RETURN QUERY SELECT row_data.pid::TEXT, row_data.dim::TEXT,
                    format('assessment %s is no longer valid: %s', row_data.source_id, p);
            END LOOP;
        END IF;
    END LOOP;
END $$;

-- 2. Waiting to publish: one row per approved assessment and covered configuration that doesn't show it.
CREATE FUNCTION assessments_waiting_to_publish()
    RETURNS TABLE (public_id TEXT, dimension TEXT, assessment_id INTEGER, reason TEXT)
LANGUAGE sql STABLE AS $$
    SELECT c.public_id::TEXT, a.dimension::TEXT, a.id,
           format('assessment %s is approved but not published here', a.id)
               || coalesce('; it can''t be published as it stands: '
                           || (SELECT string_agg(p, '; ') FROM assessment_problems(a.id) AS p), '')
    FROM assessments a
    JOIN assessment_configurations ac ON ac.assessment_id = a.id
    JOIN configurations c ON c.id = ac.configuration_id
    JOIN car_specs cs ON cs.configuration_id = c.id
    WHERE a.status = 'APPROVED'
      AND a.id IS DISTINCT FROM CASE a.dimension WHEN 'RELIABILITY' THEN cs.reliability_assessment_id
                                                 ELSE cs.aftermarket_assessment_id END
    ORDER BY c.public_id COLLATE "C", a.dimension DESC, a.id;
$$;
