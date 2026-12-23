package com.dishaclinic.controller;

import com.dishaclinic.entity.FormSubmission;
import com.dishaclinic.repository.FormSubmissionRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
public class FormSubmissionController {
    public record Request(
            @NotBlank @Pattern(regexp = "APPOINTMENT|ENQUIRY") String type,
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Pattern(regexp = "^\\+?[0-9\\s-]{10,15}$") String phone,
            @Size(max = 3000) String details) {}

    private final FormSubmissionRepository repo;

    public FormSubmissionController(FormSubmissionRepository repo) { this.repo = repo; }

    @PostMapping("/api/public/forms")
    public Map<String, Boolean> submit(@Valid @RequestBody Request r) {
        repo.save(new FormSubmission(r.type(), r.name().trim(), r.phone().trim(), r.details()));
        return Map.of("ok", true);
    }

    @GetMapping("/api/forms")
    public List<FormSubmission> list() { return repo.findTop500ByOrderByCreatedAtDesc(); }

    @DeleteMapping("/api/forms/{id}")
    public void delete(@PathVariable Long id) { repo.deleteById(id); }
}
