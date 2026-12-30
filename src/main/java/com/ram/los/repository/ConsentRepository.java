package com.ram.los.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ram.los.entity.Consent;

public interface ConsentRepository extends JpaRepository<Consent, Long> {
    List<Consent> findBySourceRef(String sourceRef);

    List<Consent> findByApplicationIdOrderByIdDesc(Long applicationId);
}
