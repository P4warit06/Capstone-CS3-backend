ALTER TABLE review_scans ADD CONSTRAINT ck_review_scans_verdict CHECK (verdict IN ('pass', 'flag', 'error'));
ALTER TABLE review_scans ADD CONSTRAINT ck_review_scans_category CHECK ((verdict = 'pass' AND category IS NULL) OR (verdict = 'flag' AND category IN ('spam', 'profanity', 'off_topic', 'personal_attack')) OR (verdict = 'error' AND (category IS NULL OR category = 'scanner_error')));
ALTER TABLE review_scans ADD CONSTRAINT fk_review_scans_review FOREIGN KEY (review_id) REFERENCES reviews (review_id) ON DELETE CASCADE;
ALTER TABLE reviews ALTER COLUMN scan_attempts SET DEFAULT 0;
