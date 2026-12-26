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

    public static String formatOvers(int legalDeliveries){
        int completed=legalDeliveries/6;
        int balls=legalDeliveries%6;
        return completed+"."+balls;
    }
}
