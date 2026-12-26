package com.krikbuzz.repository;
import com.krikbuzz.entity.ChatMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.UUID;
public interface ChatMessageRepository extends JpaRepository<ChatMessage, UUID> {
    List<ChatMessage> findTop100ByMatchIdOrderByCreatedAtDesc(String matchId);
    @Query("select m from ChatMessage m join fetch m.user u join fetch m.match c where c.id=:matchId order by m.createdAt desc")
    List<ChatMessage> findWithUsersByMatchId(@Param("matchId") String matchId);
    @Query("select m from ChatMessage m join fetch m.user where m.match.id=:matchId order by m.createdAt desc")
    List<ChatMessage> findRecentWithUsersByMatchId(@Param("matchId") String matchId, Pageable pageable);
}
