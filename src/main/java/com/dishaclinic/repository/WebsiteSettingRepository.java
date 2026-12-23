package com.dishaclinic.repository;

import com.dishaclinic.entity.WebsiteSetting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WebsiteSettingRepository extends JpaRepository<WebsiteSetting, Long> {

    /** status is WebsiteSetting.DRAFT or WebsiteSetting.PUBLISHED (one row each). */
    Optional<WebsiteSetting> findByStatus(String status);
}