package com.krikbuzz.service;

import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;

@Service
public class MatchService {
    private final MatchRepository matches;
    private final InningRepository innings;
    private final BallRepository balls;
    public MatchService(MatchRepository matches,InningRepository innings,BallRepository balls){
        this.matches=matches;this.innings=innings;this.balls=balls;
    }
    public Map<String,Object> getMatch(String id){
        var match=matches.findById(id).orElseThrow(()->new ApiException(404,"Match not found"));
        return getMatch(match);
    }

    public Map<String,Object> getMatch(com.krikbuzz.entity.Match match){
        String id=match.getId();
        var inning=innings.findByMatchIdAndInningsNumber(id,match.getCurrentInnings()).orElse(null);
        Integer runs=0;
        Integer wickets=0;
        Integer legal=0;
        if(inning!=null){
            Integer storedRuns=inning.getTotalRuns();
            Integer storedWickets=inning.getWickets();
            Integer storedLegal=inning.getLegalBalls();
            if(storedRuns!=null) runs=storedRuns;
            if(storedWickets!=null) wickets=storedWickets;
            if(storedLegal!=null) legal=storedLegal;
        }
        double overs=legal.doubleValue()/6.0;
        double rr=overs==0?0.0:runs.doubleValue()/overs;
        var recent=new java.util.ArrayList<>(balls.findTop12ByMatchIdOrderBySeqDesc(id));
        java.util.Collections.reverse(recent);
        var result=new HashMap<String,Object>();
        result.put("id",match.getId());
        result.put("teamA",match.getTeamA());
        result.put("teamB",match.getTeamB());
        result.put("status",match.getStatus());
        result.put("innings",match.getCurrentInnings());
        result.put("runs",runs);
        result.put("wickets",wickets);
        result.put("legalBalls",legal);
        result.put("overs",formatOvers(legal));
        result.put("runRate",String.format("%.2f",rr));
        result.put("recentBalls",recent.stream().map(b->{
            var item=new HashMap<String,Object>();
            item.put("runs",b.getTotalRuns());
            item.put("wicket",b.getWicket());
            item.put("seq",b.getSeq());
            item.put("commentary",b.getAiCommentary());
            return item;
        }).toList());
        return result;
    }

    public Map<String,Object> getScorecard(String id){
        var match=matches.findById(id).orElseThrow(()->new ApiException(404,"Match not found"));
        int inningsNumber=match.getCurrentInnings()==null?1:match.getCurrentInnings();
        var inning=innings.findByMatchIdAndInningsNumber(id,inningsNumber).orElse(null);
        var inningsBalls=balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc(id,inningsNumber);

        // Scope to the latest contiguous seq block for this innings so looped demo cycles never mix.
        var activeBalls=latestContiguousBlock(inningsBalls);

        var battingMap=new java.util.LinkedHashMap<String,int[]>(); // [runs, balls, fours, sixes]
        var bowlingMap=new java.util.LinkedHashMap<String,int[]>(); // [legalBalls, runsConceded, wickets]
        int totalRuns=0, totalWickets=0, totalLegal=0, totalExtras=0;

        for(var b:activeBalls){
            int br=b.getBatsmanRuns()==null?0:b.getBatsmanRuns();
            int ex=b.getExtras()==null?0:b.getExtras();
            int tr=b.getTotalRuns()==null?(br+ex):b.getTotalRuns();
            boolean legal=Boolean.TRUE.equals(b.getLegal());
            boolean wicket=Boolean.TRUE.equals(b.getWicket());

            totalRuns+=tr;
            totalExtras+=ex;
            if(wicket) totalWickets++;
            if(legal) totalLegal++;

            String batter=(b.getBatsman()==null||b.getBatsman().isBlank())?"Unknown":b.getBatsman();
            var bat=battingMap.computeIfAbsent(batter,k->new int[4]);
            bat[0]+=br;
            if(legal) bat[1]++;
            if(br==4) bat[2]++;
            if(br==6) bat[3]++;

            String bowler=(b.getBowler()==null||b.getBowler().isBlank())?"Unknown":b.getBowler();
            var bowl=bowlingMap.computeIfAbsent(bowler,k->new int[3]);
            if(legal) bowl[0]++;
            bowl[1]+=tr;
            if(wicket) bowl[2]++;
        }

        // Fall back to inning summary totals if no ball rows exist yet.
        if(activeBalls.isEmpty() && inning!=null){
            totalRuns=inning.getTotalRuns()==null?0:inning.getTotalRuns();
            totalWickets=inning.getWickets()==null?0:inning.getWickets();
            totalLegal=inning.getLegalBalls()==null?0:inning.getLegalBalls();
        }

        var batting=new java.util.ArrayList<Map<String,Object>>();
        for(var entry:battingMap.entrySet()){
            int[] st=entry.getValue();
            double sr=st[1]==0?0.0:(st[0]*100.0/st[1]);
            var row=new java.util.LinkedHashMap<String,Object>();
            row.put("name",entry.getKey());
            row.put("runs",st[0]);
            row.put("balls",st[1]);
            row.put("fours",st[2]);
            row.put("sixes",st[3]);
            row.put("strikeRate",String.format(java.util.Locale.ROOT,"%.1f",sr));
            batting.add(row);
        }

        var bowling=new java.util.ArrayList<Map<String,Object>>();
        for(var entry:bowlingMap.entrySet()){
            int[] st=entry.getValue();
            double ov=st[0]/6.0;
            double econ=ov==0?0.0:(st[1]/ov);
            var row=new java.util.LinkedHashMap<String,Object>();
            row.put("name",entry.getKey());
            row.put("overs",formatOvers(st[0]));
            row.put("runs",st[1]);
            row.put("wickets",st[2]);
            row.put("economy",String.format(java.util.Locale.ROOT,"%.2f",econ));
            bowling.add(row);
        }

        double runRate=totalLegal==0?0.0:(totalRuns/(totalLegal/6.0));
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("matchId",match.getId());
        result.put("innings",inningsNumber);
        result.put("battingTeam",inning==null?match.getTeamA():inning.getBattingTeam());
        result.put("totalRuns",totalRuns);
        result.put("wickets",totalWickets);
        result.put("extras",totalExtras);
        result.put("legalBalls",totalLegal);
        result.put("overs",formatOvers(totalLegal));
        result.put("runRate",String.format(java.util.Locale.ROOT,"%.2f",runRate));
        result.put("deliveriesCount",activeBalls.size());
        result.put("batting",batting);
        result.put("bowling",bowling);
        return result;
    }

    private static java.util.List<com.krikbuzz.entity.Ball> latestContiguousBlock(java.util.List<com.krikbuzz.entity.Ball> list){
        if(list.isEmpty()) return java.util.List.of();
        int start=list.size()-1;
        int prevSeq=list.get(start).getSeq();
        for(int i=start-1;i>=0;i--){
            int curSeq=list.get(i).getSeq();
            if(prevSeq-curSeq>1) break;
            start=i;
            prevSeq=curSeq;
        }
        return list.subList(start,list.size());
    }

    public static String formatOvers(int legalDeliveries){
        int completed=legalDeliveries/6;
        int balls=legalDeliveries%6;
        return completed+"."+balls;
    }
}
