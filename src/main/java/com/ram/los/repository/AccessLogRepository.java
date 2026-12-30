package com.ram.los.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.ram.los.entity.AccessLog;

public interface AccessLogRepository extends JpaRepository<AccessLog, Long> {
    List<AccessLog> findTop100ByApplicationIdOrderByViewedAtDesc(Long applicationId);

    /** Opening a page sends several requests at once, so the database drops the repeats. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO access_log (id, application_id, item, detail, viewed_by, viewed_at, time_slot)
            VALUES (nextval('access_log_seq'), :applicationId, :item, :detail, :viewedBy, :viewedAt, :timeSlot)
            ON CONFLICT DO NOTHING""")
    int insertOnce(@Param("applicationId") Long applicationId, @Param("item") String item,
                   @Param("detail") String detail, @Param("viewedBy") String viewedBy,
                   @Param("viewedAt") LocalDateTime viewedAt, @Param("timeSlot") long timeSlot);
}
