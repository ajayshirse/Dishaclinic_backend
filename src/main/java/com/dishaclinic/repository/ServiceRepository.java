package com.dishaclinic.repository;

import com.dishaclinic.entity.ClinicService;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ServiceRepository extends JpaRepository<ClinicService, Long> {

    Optional<ClinicService> findBySlug(String slug);

    boolean existsBySlug(String slug);

    /** Every service in the order the admin arranged them (draft order). */
    List<ClinicService> findAllByOrderByDraftOrderAscIdAsc();

    /** What the website shows: published and visible services, in their published order. */
    List<ClinicService> findByPublishedAtIsNotNullAndPublishedVisibleTrueOrderByPublishedOrderAscIdAsc();
}