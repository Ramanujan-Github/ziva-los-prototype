-- Lead entry from CKYC: search -> customer consent by OTP -> download.
-- It starts before the application exists, so application_id is filled when the lead is created.
CREATE SEQUENCE ckyc_session_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE ckyc_session (
    id              BIGINT       PRIMARY KEY,
    version         BIGINT       NOT NULL,
    client_id       VARCHAR(50)  NOT NULL,
    application_id  BIGINT       UNIQUE REFERENCES application (id),
    started_by      VARCHAR(100) NOT NULL,
    provider        VARCHAR(30)  NOT NULL,
    id_type         VARCHAR(20)  NOT NULL,
    search_pan      VARCHAR(10),
    mobile          VARCHAR(10)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    message         VARCHAR(300),
    reference       VARCHAR(100),
    masked_number   VARCHAR(20),
    masked_name     VARCHAR(200),
    consent_at      TIMESTAMP,
    otp_sends       INTEGER      NOT NULL,
    otp_attempts    INTEGER      NOT NULL,
    record_data     TEXT,
    created_at      TIMESTAMP    NOT NULL,
    fetched_at      TIMESTAMP
);

CREATE INDEX idx_ckyc_session_unlinked ON ckyc_session (created_at) WHERE application_id IS NULL;

-- Full legal names can be long, and must not be cut to fit.
ALTER TABLE application ALTER COLUMN applicant_name TYPE VARCHAR(200);
