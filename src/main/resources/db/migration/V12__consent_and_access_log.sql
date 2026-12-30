-- What the customer agreed to, in the words they were asked, and until when.
-- 'source_ref' ties it to the quick start or CKYC fetch until the application exists.
CREATE SEQUENCE consent_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE consent (
    id              BIGINT       PRIMARY KEY,
    version         BIGINT       NOT NULL,
    client_id       VARCHAR(50)  NOT NULL,
    source_ref      VARCHAR(50)  NOT NULL,
    application_id  BIGINT       REFERENCES application (id),
    purpose         VARCHAR(30)  NOT NULL,
    wording         VARCHAR(500) NOT NULL,
    given_at        TIMESTAMP    NOT NULL,
    valid_until     TIMESTAMP    NOT NULL,
    recorded_by     VARCHAR(100) NOT NULL,
    withdrawn_at    TIMESTAMP,
    withdrawn_by    VARCHAR(100)
);

CREATE INDEX idx_consent_app ON consent (application_id);
CREATE INDEX idx_consent_ref ON consent (source_ref);

-- Who looked at a customer's data. One row per person, item and 15-minute slot.
CREATE SEQUENCE access_log_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE access_log (
    id              BIGINT       PRIMARY KEY,
    application_id  BIGINT       NOT NULL REFERENCES application (id),
    item            VARCHAR(30)  NOT NULL,
    detail          VARCHAR(255) NOT NULL,
    viewed_by       VARCHAR(100) NOT NULL,
    viewed_at       TIMESTAMP    NOT NULL,
    time_slot       BIGINT       NOT NULL,
    UNIQUE (application_id, item, detail, viewed_by, time_slot)
);
