package com.krikbuzz.repository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.krikbuzz.entity.PredictionScore;
public interface PredictionScoreRepository extends JpaRepository<PredictionScore, UUID> {
    Optional<PredictionScore> findByUserIdAndMatchId(UUID userId,String matchId);
    @Query("select coalesce(sum(s.totalPoints),0) from PredictionScore s where s.user.id = :userId")
    int sumTotalPointsByUserId(@Param("userId") UUID userId);
    @Query("select s from PredictionScore s join fetch s.user u where s.match.id = :matchId order by s.totalPoints desc")
    List<PredictionScore> findByMatchIdWithUserOrderByTotalPointsDesc(@Param("matchId") String matchId);
}
