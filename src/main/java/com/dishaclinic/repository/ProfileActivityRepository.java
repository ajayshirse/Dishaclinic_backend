package com.dishaclinic.repository;

import com.dishaclinic.entity.ProfileActivity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

public interface ProfileActivityRepository extends JpaRepository<ProfileActivity, Long> {

    List<ProfileActivity> findByAdminIdOrderByCreatedAtDescIdDesc(Long adminId, Pageable page);

    List<ProfileActivity> findByAdminIdAndCategoryOrderByCreatedAtDescIdDesc(Long adminId, String category, Pageable page);

    @Transactional
    @Modifying
    @Query("delete from ProfileActivity a where a.adminId = :adminId and a.category not in :keep")
    int deleteByAdminIdExceptCategories(@org.springframework.data.repository.query.Param("adminId") Long adminId,
                                        @org.springframework.data.repository.query.Param("keep") Collection<String> keep);
}