-- Tracks with a flow (Trigger -> Report -> Approval) remember which step is open.
-- Step data is stored in form_submission under the key <TRACK_TYPE>.<step>.
ALTER TABLE track ADD COLUMN current_step VARCHAR(50);

-- Room for the new history actions (e.g. TRACK_STEP_SUBMITTED)
ALTER TABLE stage_history ALTER COLUMN action TYPE VARCHAR(30);

-- Optimistic locking, so two people can't advance the same track at once
ALTER TABLE track ADD COLUMN version BIGINT NOT NULL DEFAULT 0;