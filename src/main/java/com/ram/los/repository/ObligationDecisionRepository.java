package com.ram.los.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ram.los.entity.ObligationDecision;

public interface ObligationDecisionRepository extends JpaRepository<ObligationDecision, Long> {
    List<ObligationDecision> findByApplicationId(Long applicationId);
}
