package com.dishaclinic.service;

import java.time.LocalDate;
import java.util.List;

/**
 * Testimonials: a DRAFT set and a PUBLISHED set, kept in separate tables.
 * <pre>
 * Save Changes      -> saveDraft(list)   replaces the whole draft set
 * Preview           -> getDraft()
 * Publish           -> publish()         copies the draft set into the published set (nothing else is touched)
 * Published Preview -> getPublished()
 * Public website    -> getPublic()       published AND visible, in display order
 * </pre>
 */
public interface TestimonialService {

    /**
     * The JSON shape used in every request and response.
     * {@code id} is an opaque string. On PUT a new review may carry any temporary id (or none); the server assigns the real one
     * and returns it. {@code status} is DRAFT or PUBLISHED; the server decides it (the set the record is in), a value sent in a
     * request is only checked.
     */
    record Item(String id,
                String reviewerName,
                String reviewText,
                Integer rating,
                LocalDate reviewDate,
                String status,
                Boolean visible,
                Integer displayOrder) {
    }

    List<Item> getDraft();

    /** Replaces the complete draft set with {@code items} and returns the saved draft set. */
    List<Item> saveDraft(List<Item> items);

    /** Copies the draft set into the published set and returns the published set. */
    List<Item> publish();

    List<Item> getPublished();

    /** Published + visible only, ordered by displayOrder. */
    List<Item> getPublic();
}
