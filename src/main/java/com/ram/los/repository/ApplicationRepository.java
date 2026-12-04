package com.ram.los.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.ram.los.entity.Application;

public interface ApplicationRepository extends JpaRepository<Application, Long> {
}