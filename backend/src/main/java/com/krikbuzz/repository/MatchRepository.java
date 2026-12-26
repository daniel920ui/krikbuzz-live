package com.krikbuzz.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.krikbuzz.entity.Match;

import jakarta.persistence.LockModeType;

public interface MatchRepository extends JpaRepository<Match, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Match m where m.id=:id")
    Optional<Match> findByIdForUpdate(@Param("id") String id);
}
