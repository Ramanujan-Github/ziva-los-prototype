package com.ram.los.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

@Entity
@Table(name = "document_file")
@Data
public class DocumentFile {
    @Id
    private Long documentId;

    private byte[] content;
}