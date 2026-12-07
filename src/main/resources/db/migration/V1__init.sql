-- Sequences (Hibernate's default: one per entity, allocation size 50)
CREATE SEQUENCE application_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE track_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE stage_history_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE application (
    id               BIGINT PRIMARY KEY,
    version          BIGINT        NOT NULL,
    client_id        VARCHAR(50)   NOT NULL,
    applicant_name   VARCHAR(100)  NOT NULL,
    employment_type  VARCHAR(20)   NOT NULL,
    income           DOUBLE PRECISION NOT NULL,
    existing_emi     DOUBLE PRECISION NOT NULL,
    property_value   DOUBLE PRECISION NOT NULL,
    loan_amount      DOUBLE PRECISION NOT NULL,
    tenure_months    INTEGER       NOT NULL,
    cibil_score      INTEGER       NOT NULL,
    current_stage    VARCHAR(50)   NOT NULL,
    status           VARCHAR(20)   NOT NULL,
    created_at       TIMESTAMP(6)  NOT NULL,
    updated_at       TIMESTAMP(6)  NOT NULL
);

CREATE TABLE track (
    id              BIGINT PRIMARY KEY,
    application_id  BIGINT        NOT NULL REFERENCES application(id),
    track_type      VARCHAR(50)   NOT NULL,
    status          VARCHAR(20)   NOT NULL,
    triggered_by    VARCHAR(255),
    started_at      TIMESTAMP(6)  NOT NULL,
    cleared_at      TIMESTAMP(6)
);

CREATE TABLE stage_history (
    id              BIGINT PRIMARY KEY,
    application_id  BIGINT        NOT NULL REFERENCES application(id),
    from_stage      VARCHAR(50),
    to_stage        VARCHAR(50)   NOT NULL,
    action          VARCHAR(20)   NOT NULL,
    reason          VARCHAR(500),
    acted_by        VARCHAR(50)   NOT NULL,
    acted_at        TIMESTAMP(6)  NOT NULL
);

CREATE INDEX idx_application_client_status ON application (client_id, status);
CREATE INDEX idx_track_application ON track (application_id);
CREATE INDEX idx_history_application ON stage_history (application_id, acted_at);