package com.ram.los.repository;

import com.ram.los.entity.Track;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TrackRepository extends JpaRepository<Track, Long> {
    List<Track> findByApplicationId(Long applicationId);
    List<Track> findByApplicationIdIn(Collection<Long> applicationIds);
}
