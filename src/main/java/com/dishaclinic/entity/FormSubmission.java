package com.dishaclinic.entity;

import jakarta.persistence.*;
import java.time.Instant;

/** Appointment requests and enquiries sent from the public website. */
@Entity
@Table(name = "form_submissions")
public class FormSubmission {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(length = 20, nullable = false)
    private String type;
    @Column(length = 100, nullable = false)
    private String name;
    @Column(length = 20, nullable = false)
    private String phone;
    /** every other field of the form, as readable text */
    @Column(columnDefinition = "TEXT")
    private String details;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected FormSubmission() {}
    public FormSubmission(String type, String name, String phone, String details) {
        this.type = type; this.name = name; this.phone = phone; this.details = details;
    }
    public Long getId() { return id; }
    public String getType() { return type; }
    public String getName() { return name; }
    public String getPhone() { return phone; }
    public String getDetails() { return details; }
    public Instant getCreatedAt() { return createdAt; }
}
