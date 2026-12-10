package com.kordi_api.course.repository;

import static com.kordi_api.course.entity.QCourseRecord.courseRecord;
import static com.kordi_api.user.entity.QUser.user;

import com.kordi_api.course.dto.CourseRankingResponse;
import com.kordi_api.course.entity.Course;
import com.kordi_api.friendship.repository.FriendScope;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/** 점프 코스 랭킹 (전체 또는 나와 친구만). 빠른 기록부터, 같으면 먼저 낸 기록이 위. */
@Repository
@RequiredArgsConstructor
public class CourseRankingQueryRepository {

  private final JPAQueryFactory queryFactory;

  /**
   * @param friendsOf 이 유저와 친구만 (null이면 전체)
   */
  public List<CourseRankingResponse> findRanking(Course course, Long friendsOf, int limit) {
    var rows =
        queryFactory
            .select(user.nickname, user.profileImageUrl, courseRecord.timeMs)
            .from(courseRecord)
            .join(courseRecord.user, user)
            .where(
                courseRecord.course.eq(course),
                friendsOf == null ? null : FriendScope.meOrFriends(user.id, friendsOf))
            .orderBy(courseRecord.timeMs.asc(), courseRecord.achievedAt.asc())
            .limit(limit)
            .fetch();
    List<CourseRankingResponse> rankings = new ArrayList<>(rows.size());
    for (var row : rows) {
      rankings.add(
          new CourseRankingResponse(
              rankings.size() + 1,
              row.get(user.nickname),
              row.get(user.profileImageUrl),
              row.get(courseRecord.timeMs)));
    }
    return rankings;
  }
}
