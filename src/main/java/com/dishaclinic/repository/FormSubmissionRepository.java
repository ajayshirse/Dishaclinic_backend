package com.dishaclinic.repository;

import com.dishaclinic.entity.FormSubmission;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface FormSubmissionRepository extends JpaRepository<FormSubmission, Long> {
    List<FormSubmission> findTop500ByOrderByCreatedAtDesc();
}
