package com.dishaclinic.repository;

import com.dishaclinic.entity.TestimonialDraft;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TestimonialDraftRepository extends JpaRepository<TestimonialDraft, Long> {

    /** The whole draft set, first review first. */
    List<TestimonialDraft> findAllByOrderByDisplayOrderAsc();
}
