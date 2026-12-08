package com.ram.los.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ram.los.entity.FormSubmission;

public interface FormSubmissionRepository extends JpaRepository<FormSubmission, Long> {
    List<FormSubmission> findByApplicationId(Long applicationId);
    Optional<FormSubmission> findByApplicationIdAndFormKey(Long applicationId, String formKey);
}