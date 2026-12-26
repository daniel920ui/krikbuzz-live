package com.krikbuzz.repository;
import com.krikbuzz.entity.Inning;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
public interface InningRepository extends JpaRepository<Inning, UUID> {
    Optional<Inning> findByMatchIdAndInningsNumber(String matchId, Integer inningsNumber);
}
