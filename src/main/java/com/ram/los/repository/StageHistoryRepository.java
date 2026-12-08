package com.ram.los.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ram.los.entity.StageHistory;
import com.ram.los.enums.HistoryAction;

public interface StageHistoryRepository extends JpaRepository<StageHistory, Long> {
    List<StageHistory> findByApplicationIdOrderByActedAtAsc(Long applicationId);

    /** One client's history entries of a kind, newest first. */
    @Query("""
            SELECT h FROM StageHistory h, Application a
            WHERE a.id = h.applicationId AND a.clientId = :clientId AND h.action = :action
            ORDER BY h.actedAt DESC""")
    List<StageHistory> findByClientAndAction(@Param("clientId") String clientId,
                                             @Param("action") HistoryAction action);
}
