package com.krikbuzz.repository;
import com.krikbuzz.entity.Prediction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
public interface PredictionRepository extends JpaRepository<Prediction, UUID> {
    Optional<Prediction> findByUserIdAndMatchIdAndInningsAndOverNumber(UUID userId,String matchId,Integer innings,Integer over);
    List<Prediction> findByMatchIdAndInningsAndOverNumber(String matchId,Integer innings,Integer over);
    List<Prediction> findByMatchIdAndUserId(String matchId,UUID userId);
    @Query("select p from Prediction p join fetch p.user where p.match.id = :matchId")
    List<Prediction> findByMatchIdWithUser(@Param("matchId") String matchId);
    @Query("select p from Prediction p join fetch p.match where p.user.id = :userId order by p.createdAt desc")
    List<Prediction> findByUserIdWithMatch(@Param("userId") UUID userId);
}
