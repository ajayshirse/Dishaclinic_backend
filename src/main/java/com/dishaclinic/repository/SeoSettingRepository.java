package com.dishaclinic.repository;

import com.dishaclinic.entity.SeoSetting;
import org.springframework.data.jpa.repository.JpaRepository;

/** The SEO state is a single row (id = 1), so findById / save are all that is needed. */
public interface SeoSettingRepository extends JpaRepository<SeoSetting, Long> {
}
