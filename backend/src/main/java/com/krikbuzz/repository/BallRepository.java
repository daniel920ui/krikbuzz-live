package com.krikbuzz.repository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.krikbuzz.entity.Ball;
public interface BallRepository extends JpaRepository<Ball, UUID> {
    List<Ball> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, Integer seq);
    @Query("select b from Ball b join fetch b.inning i where b.match.id = :matchId and b.seq > :seq order by b.seq asc")
    List<Ball> replayByMatchAndSequence(@Param("matchId") String matchId,@Param("seq") Integer seq);
    Optional<Ball> findTopByMatchIdOrderBySeqDesc(String matchId);
    List<Ball> findTop12ByMatchIdOrderBySeqDesc(String matchId);
    List<Ball> findByMatchIdOrderBySeqAsc(String matchId);
    List<Ball> findByMatchIdAndInningInningsNumberOrderBySeqAsc(String matchId,Integer inningsNumber);
    List<Ball> findByMatchIdAndInningInningsNumberAndOverNumberOrderBySeqAsc(String matchId,Integer inningsNumber,Integer overNumber);
    @Query("select coalesce(sum(b.totalRuns),0) from Ball b where b.match.id=:matchId")
    int sumRuns(String matchId);
    @Query("select count(b) from Ball b where b.match.id=:matchId and b.wicket=true")
    long countWickets(String matchId);
}
