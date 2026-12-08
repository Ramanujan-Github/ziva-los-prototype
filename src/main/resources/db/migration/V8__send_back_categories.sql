-- R7: every send-back carries a reason category, so rework can be counted by stage and cause.
ALTER TABLE stage_history ADD COLUMN category VARCHAR(40);
CREATE INDEX idx_stage_history_action ON stage_history (action, acted_at);
