package com.krikbuzz.entity;

import jakarta.persistence.*;

@Entity @Table(name="innings", uniqueConstraints=@UniqueConstraint(columnNames={"match_id","innings_number"}))
public class Inning {
    @Id @GeneratedValue(strategy=GenerationType.UUID) private java.util.UUID id;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="match_id", nullable=false) private Match match;
    @Column(name="innings_number", nullable=false) private Integer inningsNumber;
    @Column(name="batting_team", nullable=false) private String battingTeam;
    @Column(name="total_runs", nullable=false) private Integer totalRuns=0;
    @Column(nullable=false) private Integer wickets=0;
    @Column(name="legal_balls", nullable=false) private Integer legalBalls=0;
    @Column(nullable=false) private String status="LIVE";

    public java.util.UUID getId(){return id;} public void setId(java.util.UUID v){id=v;}
    public Match getMatch(){return match;} public void setMatch(Match v){match=v;}
    public Integer getInningsNumber(){return inningsNumber;} public void setInningsNumber(Integer v){inningsNumber=v;}
    public String getBattingTeam(){return battingTeam;} public void setBattingTeam(String v){battingTeam=v;}
    public Integer getTotalRuns(){return totalRuns;} public void setTotalRuns(Integer v){totalRuns=v;}
    public Integer getWickets(){return wickets;} public void setWickets(Integer v){wickets=v;}
    public Integer getLegalBalls(){return legalBalls;} public void setLegalBalls(Integer v){legalBalls=v;}
    public String getStatus(){return status;} public void setStatus(String v){status=v;}
}
