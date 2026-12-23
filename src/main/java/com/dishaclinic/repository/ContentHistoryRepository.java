package com.dishaclinic.repository;

import com.dishaclinic.entity.ContentHistory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ContentHistoryRepository extends JpaRepository<ContentHistory, Long> {

    /** Newest first. */
    List<ContentHistory> findByUnitOrderByCreatedAtDescIdDesc(String unit, Pageable page);

    /** Lines that still hold a restorable version, newest first. */
    List<ContentHistory> findByUnitAndSnapshotIsNotNullOrderByCreatedAtDescIdDesc(String unit);
}