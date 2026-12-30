package com.ram.los.entity;

import java.time.LocalDateTime;

import com.ram.los.enums.ViewedItem;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Data;

/** Someone looked at a customer's data. */
@Entity
@Data
public class AccessLog {
    @Id
    @GeneratedValue
    private Long id;
    private Long applicationId;

    @Enumerated(EnumType.STRING)
    private ViewedItem item;
    private String detail;               // the document's name, or empty

    private String viewedBy;
    private LocalDateTime viewedAt;
    private Long timeSlot;
}
