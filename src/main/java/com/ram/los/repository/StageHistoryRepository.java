package com.ram.los.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ram.los.entity.StageHistory;

public interface StageHistoryRepository extends JpaRepository<StageHistory, Long> {
    List<StageHistory> findByApplicationIdOrderByActedAtAsc(Long applicationId);
}