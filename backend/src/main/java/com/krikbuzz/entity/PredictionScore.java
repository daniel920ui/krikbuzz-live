package com.krikbuzz.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name="prediction_scores", uniqueConstraints=@UniqueConstraint(columnNames={"user_id","match_id"}))
public class PredictionScore {
    @Id @GeneratedValue(strategy=GenerationType.UUID) private UUID id;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="user_id", nullable=false) private User user;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="match_id", nullable=false) private Match match;
    @Column(name="total_points", nullable=false) private Integer totalPoints=0;
    @Column(name="correct_predictions", nullable=false) private Integer correctPredictions=0;
    @Column(name="updated_at", nullable=false) private Instant updatedAt=Instant.now();
    public UUID getId(){return id;} public void setId(UUID v){id=v;}
    public User getUser(){return user;} public void setUser(User v){user=v;}
    public Match getMatch(){return match;} public void setMatch(Match v){match=v;}
    public Integer getTotalPoints(){return totalPoints;} public void setTotalPoints(Integer v){totalPoints=v;}
    public Integer getCorrectPredictions(){return correctPredictions;} public void setCorrectPredictions(Integer v){correctPredictions=v;}
    public Instant getUpdatedAt(){return updatedAt;} public void setUpdatedAt(Instant v){updatedAt=v;}
}
