package com.ram.los.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ram.los.entity.FormSubmission;

public interface FormSubmissionRepository extends JpaRepository<FormSubmission, Long> {
    List<FormSubmission> findByApplicationId(Long applicationId);
    Optional<FormSubmission> findByApplicationIdAndFormKey(Long applicationId, String formKey);

    /** Other applications of the same client whose form has the same value in a field (dedupe). */
    @Query(value = """
            SELECT f.application_id FROM form_submission f
            JOIN application a ON a.id = f.application_id
            WHERE f.form_key = :formKey
              AND a.client_id = :clientId
              AND f.application_id <> :appId
              AND CAST(f.data AS jsonb) ->> :field = :value
            ORDER BY f.application_id""", nativeQuery = true)
    List<Long> findMatches(@Param("formKey") String formKey, @Param("field") String field,
                           @Param("value") String value, @Param("clientId") String clientId,
                           @Param("appId") Long appId);
}