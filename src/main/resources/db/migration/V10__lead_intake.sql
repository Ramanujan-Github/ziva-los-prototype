-- Quick start: a lead built from PAN, mobile and loan amount, with the rest fetched.
CREATE SEQUENCE lead_intake_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE lead_intake (
    id                   BIGINT        PRIMARY KEY,
    version              BIGINT        NOT NULL,
    client_id            VARCHAR(50)   NOT NULL,
    started_by           VARCHAR(100)  NOT NULL,
    application_id       BIGINT        UNIQUE REFERENCES application (id),
    pan                  VARCHAR(10)   NOT NULL,
    mobile               VARCHAR(10)   NOT NULL,
    loan_amount          NUMERIC(15,2) NOT NULL,
    ckyc_id              BIGINT,
    digilocker_ref       VARCHAR(100),
    digilocker_attempts  INTEGER       NOT NULL,
    identity_source      VARCHAR(20),
    identity_data        TEXT,
    identity_at          TIMESTAMP,
    outcomes             TEXT          NOT NULL,
    pan_result           TEXT          NOT NULL,
    bureau_result        TEXT,
    bank_result          TEXT,
    created_at           TIMESTAMP     NOT NULL
);

CREATE INDEX idx_lead_intake_unlinked ON lead_intake (created_at) WHERE application_id IS NULL;
