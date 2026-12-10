CREATE TABLE review_submissions (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  attempt_id VARCHAR(36) NOT NULL,
  outcomes VARCHAR(1100) NOT NULL,
  due_count BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_review_submission_user_attempt (user_id, attempt_id),
  CONSTRAINT fk_review_submission_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB;
