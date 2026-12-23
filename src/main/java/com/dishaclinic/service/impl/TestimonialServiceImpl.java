package com.dishaclinic.service.impl;

import com.dishaclinic.entity.TestimonialDraft;
import com.dishaclinic.entity.TestimonialPublished;
import com.dishaclinic.repository.TestimonialDraftRepository;
import com.dishaclinic.repository.TestimonialPublishedRepository;
import com.dishaclinic.service.TestimonialService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class TestimonialServiceImpl implements TestimonialService {

    static final int MAX_NAME = 100;
    static final int MAX_TEXT = 1000;
    static final int MAX_ITEMS = 500;
    private static final ZoneId CLINIC_ZONE = ZoneId.of("Asia/Kolkata");

    @Autowired
    private TestimonialDraftRepository drafts;

    @Autowired
    private TestimonialPublishedRepository published;

    /* =================== reads =================*/

    @Override
    @Transactional(readOnly = true)
    public List<Item> getDraft() {
        List<Item> out = new ArrayList<>();
        for (TestimonialDraft d : drafts.findAllByOrderByDisplayOrderAsc()) out.add(toItem(d));
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Item> getPublished() {
        return toItems(published.findAllByOrderByDisplayOrderAsc());
    }

    @Override
    @Transactional(readOnly = true)
    public List<Item> getPublic() {
        return toItems(published.findByVisibleTrueOrderByDisplayOrderAsc());
    }

    /* ==================== Save Changes ==================== */

    @Override
    @Transactional
    public List<Item> saveDraft(List<Item> items) {
        if (items == null) {
            throw bad("Send the complete list of testimonials as a JSON array (use [] to clear the draft).");
        }
        List<Clean> clean = validate(items);

        Map<Long, TestimonialDraft> existing = new HashMap<>();
        for (TestimonialDraft d : drafts.findAll()) existing.put(d.getId(), d);

        Set<Long> keep = new HashSet<>();
        List<TestimonialDraft> toSave = new ArrayList<>();
        for (Clean c : clean) {
            TestimonialDraft d = c.id != null ? existing.get(c.id) : null;
            if (d == null) {
                d = new TestimonialDraft();      // new review (or an unknown / temporary id): the database assigns the real id
            } else {
                keep.add(d.getId());
            }
            d.setReviewerName(c.name);
            d.setReviewText(c.text);
            d.setRating(c.rating);
            d.setReviewDate(c.date);
            d.setVisible(c.visible);
            d.setDisplayOrder(c.order);
            toSave.add(d);
        }

        List<TestimonialDraft> gone = new ArrayList<>();
        for (TestimonialDraft d : existing.values()) {
            if (!keep.contains(d.getId())) gone.add(d);
        }
        if (!gone.isEmpty()) drafts.deleteAll(gone);
        drafts.saveAll(toSave);
        drafts.flush();

        return getDraft();
    }

    /* ======================= Publish =========================== */

    /** Only the published table is written. The draft set is left exactly as it is, and nothing outside the database is touched. */
    @Override
    @Transactional
    public List<Item> publish() {
        List<TestimonialDraft> source = drafts.findAllByOrderByDisplayOrderAsc();

        Map<Long, TestimonialPublished> current = new HashMap<>();
        for (TestimonialPublished p : published.findAll()) current.put(p.getId(), p);

        Instant now = Instant.now();
        Set<Long> keep = new HashSet<>();
        List<TestimonialPublished> toSave = new ArrayList<>();
        for (TestimonialDraft d : source) {
            TestimonialPublished p = current.get(d.getId());
            if (p == null) {
                p = new TestimonialPublished();
                p.setId(d.getId());               // same id as the draft row
            }
            keep.add(d.getId());
            p.setReviewerName(d.getReviewerName());
            p.setReviewText(d.getReviewText());
            p.setRating(d.getRating());
            p.setReviewDate(d.getReviewDate());
            p.setVisible(d.isVisible());
            p.setDisplayOrder(d.getDisplayOrder());
            p.setPublishedAt(now);
            toSave.add(p);
        }

        List<TestimonialPublished> gone = new ArrayList<>();
        for (TestimonialPublished p : current.values()) {
            if (!keep.contains(p.getId())) gone.add(p);
        }
        if (!gone.isEmpty()) published.deleteAll(gone);
        published.saveAll(toSave);
        published.flush();

        return getPublished();
    }

    /* ======================= validation =======================*/

    /** A checked, trimmed review ready to be stored. */
    private static final class Clean {
        Long id;
        String name;
        String text;
        int rating;
        LocalDate date;
        boolean visible;
        int order;
    }

    private List<Clean> validate(List<Item> items) {
        if (items.size() > MAX_ITEMS) {
            throw bad("Too many testimonials: at most " + MAX_ITEMS + " are allowed.");
        }
        LocalDate today = LocalDate.now(CLINIC_ZONE);
        List<String> errors = new ArrayList<>();
        List<Clean> out = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();

        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            String at = "Review " + (i + 1) + ": ";
            if (it == null) {
                errors.add(at + "is empty.");
                continue;
            }
            Clean c = new Clean();

            String id = it.id() == null ? "" : it.id().trim();
            if (!id.isEmpty() && !seenIds.add(id)) errors.add(at + "id \"" + id + "\" is used more than once.");
            c.id = parseId(id);

            c.name = it.reviewerName() == null ? "" : it.reviewerName().trim();
            if (c.name.isEmpty()) errors.add(at + "reviewerName is required.");
            else if (c.name.length() > MAX_NAME) errors.add(at + "reviewerName can be at most " + MAX_NAME + " characters.");

            c.text = it.reviewText() == null ? "" : it.reviewText().trim();
            if (c.text.isEmpty()) errors.add(at + "reviewText is required.");
            else if (c.text.length() > MAX_TEXT) errors.add(at + "reviewText can be at most " + MAX_TEXT + " characters.");

            if (it.rating() == null) errors.add(at + "rating is required.");
            else if (it.rating() < 1 || it.rating() > 5) errors.add(at + "rating must be a whole number from 1 to 5.");
            else c.rating = it.rating();

            if (it.reviewDate() == null) errors.add(at + "reviewDate is required (yyyy-MM-dd).");
            else if (it.reviewDate().isAfter(today)) errors.add(at + "reviewDate cannot be in the future.");
            else c.date = it.reviewDate();

            if (it.status() != null && !it.status().isBlank()
                    && !TestimonialDraft.STATUS.equalsIgnoreCase(it.status().trim())
                    && !TestimonialPublished.STATUS.equalsIgnoreCase(it.status().trim())) {
                errors.add(at + "status must be DRAFT or PUBLISHED.");
            }

            c.visible = it.visible() == null || it.visible();

            if (it.displayOrder() == null) errors.add(at + "displayOrder is required.");
            else if (it.displayOrder() < 1 || it.displayOrder() > items.size()) {
                errors.add(at + "displayOrder must be a whole number from 1 to " + items.size() + ".");
            } else c.order = it.displayOrder();

            out.add(c);
        }

        // displayOrder must be unique and sequential: exactly 1..n, each used once.
        Set<Integer> usedOrders = new HashSet<>();
        Set<Integer> duplicates = new HashSet<>();
        for (Item it : items) {
            if (it == null || it.displayOrder() == null) continue;
            int o = it.displayOrder();
            if (o >= 1 && o <= items.size() && !usedOrders.add(o)) duplicates.add(o);
        }
        if (!duplicates.isEmpty()) {
            List<Integer> d = new ArrayList<>(duplicates);
            d.sort(Comparator.naturalOrder());
            errors.add("displayOrder must be unique, but " + d + (d.size() == 1 ? " is" : " are") + " used more than once.");
        }

        if (!errors.isEmpty()) {
            int shown = Math.min(errors.size(), 5);
            String msg = String.join(" ", errors.subList(0, shown));
            if (errors.size() > shown) msg += " (and " + (errors.size() - shown) + " more problem" + (errors.size() - shown == 1 ? "" : "s") + ")";
            throw bad(msg);
        }
        return out;
    }

    /** The id of an existing draft row as a number, or null for a new review / a temporary client id. */
    private static Long parseId(String id) {
        if (id == null || id.isEmpty()) return null;
        for (int i = 0; i < id.length(); i++) {
            if (!Character.isDigit(id.charAt(i)) || id.charAt(i) > '9') return null;
        }
        if (id.length() > 18) return null;
        return Long.valueOf(id);
    }

    /* ==================== mapping ======================= */

    private static List<Item> toItems(List<TestimonialPublished> rows) {
        List<Item> out = new ArrayList<>();
        for (TestimonialPublished p : rows) out.add(toItem(p));
        return out;
    }

    private static Item toItem(TestimonialDraft d) {
        return new Item(String.valueOf(d.getId()), d.getReviewerName(), d.getReviewText(), d.getRating(), d.getReviewDate(),
                d.getStatus(), d.isVisible(), d.getDisplayOrder());
    }

    private static Item toItem(TestimonialPublished p) {
        return new Item(String.valueOf(p.getId()), p.getReviewerName(), p.getReviewText(), p.getRating(), p.getReviewDate(),
                p.getStatus(), p.isVisible(), p.getDisplayOrder());
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
