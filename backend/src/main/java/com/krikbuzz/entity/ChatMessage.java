package com.krikbuzz.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name="chat_messages")
public class ChatMessage {
    @Id @GeneratedValue(strategy=GenerationType.UUID) private UUID id;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="user_id", nullable=false) private User user;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="match_id", nullable=false) private Match match;
    @Column(nullable=false, length=500) private String message;
    @Column(name="moderation_status", nullable=false) private String moderationStatus="APPROVED";
    @Column(name="created_at", nullable=false) private Instant createdAt=Instant.now();
    public UUID getId(){return id;} public void setId(UUID v){id=v;}
    public User getUser(){return user;} public void setUser(User v){user=v;}
    public Match getMatch(){return match;} public void setMatch(Match v){match=v;}
    public String getMessage(){return message;} public void setMessage(String v){message=v;}
    public String getModerationStatus(){return moderationStatus;} public void setModerationStatus(String v){moderationStatus=v;}
    public Instant getCreatedAt(){return createdAt;} public void setCreatedAt(Instant v){createdAt=v;}
}
