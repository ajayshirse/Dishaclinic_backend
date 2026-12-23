package com.dishaclinic.repository;

import com.dishaclinic.entity.TestimonialPublished;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TestimonialPublishedRepository extends JpaRepository<TestimonialPublished, Long> {

    /** The whole published set (visible and hidden), first review first. */
    List<TestimonialPublished> findAllByOrderByDisplayOrderAsc();

    /** What the public website shows: published AND visible, in display order. */
    List<TestimonialPublished> findByVisibleTrueOrderByDisplayOrderAsc();
}
