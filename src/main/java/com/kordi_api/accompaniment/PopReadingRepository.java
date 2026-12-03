package com.kordi_api.accompaniment;

import java.util.List;
import org.springframework.data.repository.Repository;

interface PopReadingRepository extends Repository<PopReadingRecord, Long> {
  List<PopReadingRecord> findAllByUserIdOrderByStartedAtAsc(long userId);

  PopReadingRecord save(PopReadingRecord record);
}
