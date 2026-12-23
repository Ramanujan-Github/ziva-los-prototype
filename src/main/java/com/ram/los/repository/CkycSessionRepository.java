package com.ram.los.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ram.los.entity.CkycSession;

public interface CkycSessionRepository extends JpaRepository<CkycSession, Long> {
    Optional<CkycSession> findByApplicationId(Long applicationId);

    /** Personal data fetched for a lead that was never created is not kept. */
    void deleteByApplicationIdIsNullAndCreatedAtBefore(LocalDateTime cutoff);
}
