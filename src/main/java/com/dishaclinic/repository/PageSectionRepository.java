package com.dishaclinic.repository;

import com.dishaclinic.entity.PageSection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PageSectionRepository extends JpaRepository<PageSection, Long> {

    /** The draft, in the order the admin arranged it. */
    List<PageSection> findByPageIdOrderByDraftPositionAsc(Long pageId);

    /** What is live on the website, in its published order. */
    List<PageSection> findByPageIdAndPublishedPositionIsNotNullOrderByPublishedPositionAsc(Long pageId);
}