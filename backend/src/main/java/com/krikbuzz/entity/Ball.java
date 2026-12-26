package com.krikbuzz.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity @Table(name="balls", uniqueConstraints=@UniqueConstraint(columnNames={"match_id","seq"}),
 indexes=@Index(name="idx_balls_match_seq", columnList="match_id,seq"))
public class Ball {
    @Id @GeneratedValue(strategy=GenerationType.UUID) private java.util.UUID id;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="match_id", nullable=false) private Match match;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="innings_id", nullable=false) private Inning inning;
    @Column(nullable=false) private Integer seq;
    @Column(name="over_number", nullable=false) private Integer overNumber;
    @Column(name="ball_number", nullable=false) private Integer ballNumber;
    @Column(name="batsman_runs", nullable=false) private Integer batsmanRuns=0;
    @Column(nullable=false) private Integer extras=0;
    @Column(name="total_runs", nullable=false) private Integer totalRuns=0;
    @Column(name="is_wicket", nullable=false) private Boolean wicket=false;
    @Column(name="is_legal", nullable=false) private Boolean legal=true;
    @Column(nullable=false) private String batsman="R. Sharma";
    @Column(nullable=false) private String bowler="J. Bumrah";
    @Column(name="ai_commentary", columnDefinition="TEXT") private String aiCommentary="";
    @Column(name="ai_generated", nullable=false) private Boolean aiGenerated=false;
    @Column(name="created_at", nullable=false) private Instant createdAt=Instant.now();

    public java.util.UUID getId(){return id;} public void setId(java.util.UUID v){id=v;}
    public Match getMatch(){return match;} public void setMatch(Match v){match=v;}
    public Inning getInning(){return inning;} public void setInning(Inning v){inning=v;}
    public Integer getSeq(){return seq;} public void setSeq(Integer v){seq=v;}
    public Integer getOverNumber(){return overNumber;} public void setOverNumber(Integer v){overNumber=v;}
    public Integer getBallNumber(){return ballNumber;} public void setBallNumber(Integer v){ballNumber=v;}
    public Integer getBatsmanRuns(){return batsmanRuns;} public void setBatsmanRuns(Integer v){batsmanRuns=v;}
    public Integer getExtras(){return extras;} public void setExtras(Integer v){extras=v;}
    public Integer getTotalRuns(){return totalRuns;} public void setTotalRuns(Integer v){totalRuns=v;}
    public Boolean getWicket(){return wicket;} public void setWicket(Boolean v){wicket=v;}
    public Boolean getLegal(){return legal;} public void setLegal(Boolean v){legal=v;}
    public String getBatsman(){return batsman;} public void setBatsman(String v){batsman=v;}
    public String getBowler(){return bowler;} public void setBowler(String v){bowler=v;}
    public String getAiCommentary(){return aiCommentary;} public void setAiCommentary(String v){aiCommentary=v;}
    public Boolean getAiGenerated(){return aiGenerated;} public void setAiGenerated(Boolean v){aiGenerated=v;}
    public Instant getCreatedAt(){return createdAt;} public void setCreatedAt(Instant v){createdAt=v;}
}
