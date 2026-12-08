package com.ram.los.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ram.los.entity.IntegrationCall;

public interface IntegrationCallRepository extends JpaRepository<IntegrationCall, Long> {
    List<IntegrationCall> findByApplicationIdOrderByCalledAtDescIdDesc(Long applicationId);
}
