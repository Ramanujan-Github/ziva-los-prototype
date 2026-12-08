CREATE SEQUENCE form_submission_seq START WITH 1 INCREMENT BY 50;

-- One row per (application, form). Data is the JSON of the form's values.
CREATE TABLE form_submission (
    id              BIGINT PRIMARY KEY,
    version         BIGINT        NOT NULL,
    application_id  BIGINT        NOT NULL REFERENCES application(id),
    form_key        VARCHAR(50)   NOT NULL,
    data            TEXT          NOT NULL,
    status          VARCHAR(20)   NOT NULL,
    updated_by      VARCHAR(50)   NOT NULL,
    updated_at      TIMESTAMP(6)  NOT NULL,
    submitted_by    VARCHAR(50),
    submitted_at    TIMESTAMP(6),
    UNIQUE (application_id, form_key)
);