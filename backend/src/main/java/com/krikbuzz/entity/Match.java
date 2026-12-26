package com.krikbuzz.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name="matches")
public class Match {
    @Id private String id;
    @Column(name="team_a", nullable=false) private String teamA;
    @Column(name="team_b", nullable=false) private String teamB;
    @Column(nullable=false) private String status = "LIVE";
    @Column(name="current_innings") private Integer currentInnings = 1;
    @Column(name="created_at", nullable=false) private Instant createdAt = Instant.now();

    public String getId(){return id;} public void setId(String id){this.id=id;}
    public String getTeamA(){return teamA;} public void setTeamA(String v){teamA=v;}
    public String getTeamB(){return teamB;} public void setTeamB(String v){teamB=v;}
    public String getStatus(){return status;} public void setStatus(String v){status=v;}
    public Integer getCurrentInnings(){return currentInnings;} public void setCurrentInnings(Integer v){currentInnings=v;}
    public Instant getCreatedAt(){return createdAt;} public void setCreatedAt(Instant v){createdAt=v;}
}
