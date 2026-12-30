package com.ram.los.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ram.los.entity.CoApplicantCheck;

public interface CoApplicantCheckRepository extends JpaRepository<CoApplicantCheck, Long> {
    List<CoApplicantCheck> findByApplicationIdOrderByIdDesc(Long applicationId);
}
