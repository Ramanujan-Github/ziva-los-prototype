CREATE SEQUENCE document_seq START WITH 1 INCREMENT BY 50;

-- Metadata: one current document per (application, type)
CREATE TABLE document (
    id                BIGINT PRIMARY KEY,
    version           BIGINT        NOT NULL,
    application_id    BIGINT        NOT NULL REFERENCES application(id),
    doc_type          VARCHAR(50)   NOT NULL,
    file_name         VARCHAR(255)  NOT NULL,
    content_type      VARCHAR(100)  NOT NULL,
    size_bytes        BIGINT        NOT NULL,
    sha256            VARCHAR(64)   NOT NULL,
    status            VARCHAR(20)   NOT NULL,
    rejection_reason  VARCHAR(500),
    uploaded_by       VARCHAR(50)   NOT NULL,
    uploaded_at       TIMESTAMP(6)  NOT NULL,
    reviewed_by       VARCHAR(50),
    reviewed_at       TIMESTAMP(6),
    UNIQUE (application_id, doc_type)
);

-- File bytes kept separately so listing documents never loads file contents
CREATE TABLE document_file (
    document_id  BIGINT PRIMARY KEY REFERENCES document(id) ON DELETE CASCADE,
    content      BYTEA  NOT NULL
);