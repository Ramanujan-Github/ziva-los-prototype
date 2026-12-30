-- The checks run on a co-applicant: PAN, credit report, bank statements and our own loan records.
-- One row per run. The latest one for the same PAN and name counts.
CREATE SEQUENCE co_applicant_check_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE co_applicant_check (
    id              BIGINT       PRIMARY KEY,
    application_id  BIGINT       NOT NULL REFERENCES application (id),
    pan             VARCHAR(10)  NOT NULL,
    name            VARCHAR(200) NOT NULL,
    passed          BOOLEAN      NOT NULL,
    note            VARCHAR(300),
    results         TEXT         NOT NULL,
    checked_by      VARCHAR(100) NOT NULL,
    checked_at      TIMESTAMP    NOT NULL
);

CREATE INDEX idx_co_applicant_check_app ON co_applicant_check (application_id);

-- Whose consent it is. Empty for the applicant.
ALTER TABLE consent ADD COLUMN person VARCHAR(200);
