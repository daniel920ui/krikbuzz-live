package com.krikbuzz.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name="predictions",
 uniqueConstraints=@UniqueConstraint(name="uk_prediction", columnNames={"user_id","match_id","innings","over_number"}))
public class Prediction {
    @Id @GeneratedValue(strategy=GenerationType.UUID) private UUID id;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="user_id", nullable=false) private User user;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="match_id", nullable=false) private Match match;
    @Column(nullable=false) private Integer innings;
    @Column(name="over_number", nullable=false) private Integer overNumber;
    @Column(nullable=false) private String bucket;
    @Column private Integer points=0;
    @Column(name="scored", nullable=false) private Boolean scored=false;
    @Column(name="created_at", nullable=false) private Instant createdAt=Instant.now();
    public UUID getId(){return id;} public void setId(UUID v){id=v;}
    public User getUser(){return user;} public void setUser(User v){user=v;}
    public Match getMatch(){return match;} public void setMatch(Match v){match=v;}
    public Integer getInnings(){return innings;} public void setInnings(Integer v){innings=v;}
    public Integer getOverNumber(){return overNumber;} public void setOverNumber(Integer v){overNumber=v;}
    public String getBucket(){return bucket;} public void setBucket(String v){bucket=v;}
    public Integer getPoints(){return points;} public void setPoints(Integer v){points=v;}
    public Boolean getScored(){return scored;} public void setScored(Boolean v){scored=v;}
    public Instant getCreatedAt(){return createdAt;} public void setCreatedAt(Instant v){createdAt=v;}
}
