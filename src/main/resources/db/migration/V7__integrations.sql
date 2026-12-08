-- Every call to an outside service (PAN check, bureau, penny drop, account aggregator),
-- kept as a log: what was asked, what came back, who asked, how long it took.
CREATE SEQUENCE integration_call_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE integration_call (
    id              BIGINT       PRIMARY KEY,
    application_id  BIGINT       NOT NULL REFERENCES application (id),
    kind            VARCHAR(30)  NOT NULL,
    provider        VARCHAR(30)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    summary         VARCHAR(300),
    request         TEXT,
    response        TEXT,
    duration_ms     INTEGER      NOT NULL,
    called_by       VARCHAR(100) NOT NULL,
    called_at       TIMESTAMP    NOT NULL
);

CREATE INDEX idx_integration_call_app ON integration_call (application_id, kind, called_at);
