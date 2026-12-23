-- Run ONCE only if the database was used before this update (old service addresses).
-- Take a backup first. This removes the old service rows; the admin panel creates the new ones on the next visit to Services.
DELETE FROM clinic_services WHERE slug IN ('piles-haemorrhoid-surgery', 'fissure-treatment', 'fistula-treatment', 'pilonidal-sinus-surgery', 'hernia-repair-surgery', 'appendix-surgery', 'gallbladder-stone-surgery');
