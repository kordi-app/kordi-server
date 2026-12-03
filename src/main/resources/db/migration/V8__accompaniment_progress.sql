CREATE TABLE accompaniment_progress (
  best_matched int NOT NULL,
  best_on_time int NOT NULL,
  id bigint NOT NULL AUTO_INCREMENT,
  last_practiced_at datetime(6) NOT NULL,
  lesson varchar(8) NOT NULL,
  mode varchar(8) NOT NULL,
  user_id bigint NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_accompaniment_progress_user_lesson_mode (user_id, lesson, mode),
  CONSTRAINT fk_accompaniment_progress_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB;
