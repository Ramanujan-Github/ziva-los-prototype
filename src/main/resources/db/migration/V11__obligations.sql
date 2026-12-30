-- What the customer said they pay in EMIs, kept apart from the figure used for FOIR.
-- Empty for files created before this check existed.
ALTER TABLE application ADD COLUMN declared_emi NUMERIC(15,2);

-- One decision per line of the obligations check: count it or not, and the customer's explanation.
CREATE SEQUENCE obligation_decision_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE obligation_decision (
    id              BIGINT       PRIMARY KEY,
    version         BIGINT       NOT NULL,
    application_id  BIGINT       NOT NULL REFERENCES application (id),
    line_key        VARCHAR(120) NOT NULL,
    counted         BOOLEAN      NOT NULL,
    explanation     VARCHAR(300) NOT NULL,
    decided_by      VARCHAR(100) NOT NULL,
    decided_at      TIMESTAMP    NOT NULL,
    UNIQUE (application_id, line_key)
);
