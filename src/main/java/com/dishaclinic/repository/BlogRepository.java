package com.dishaclinic.repository;

import com.dishaclinic.entity.Blog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BlogRepository extends JpaRepository<Blog, Long> {

    Optional<Blog> findBySlug(String slug);

    boolean existsBySlug(String slug);

    /** Every article, newest first (by the draft publish date). */
    List<Blog> findAllByOrderByDraftDateDescIdDesc();

    /** What the website shows: published and visible articles, newest first (by the published date). */
    List<Blog> findByPublishedAtIsNotNullAndPublishedVisibleTrueOrderByPublishedDateDescIdDesc();
}