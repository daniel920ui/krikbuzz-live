package com.krikbuzz.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.krikbuzz.dto.ApiDtos.LeaderboardDto;
import com.krikbuzz.repository.PredictionRepository;
import com.krikbuzz.repository.PredictionScoreRepository;

@Service
public class LeaderboardService {
    private final PredictionScoreRepository scores;
    private final PredictionRepository predictions;
    public LeaderboardService(PredictionScoreRepository scores,PredictionRepository predictions){this.scores=scores;this.predictions=predictions;}
    @Transactional(readOnly=true)
    public List<LeaderboardDto> leaderboard(String matchId){
        var list=scores.findByMatchIdWithUserOrderByTotalPointsDesc(matchId);
        var attemptsByUser=new java.util.HashMap<java.util.UUID,Long>();
        for(var p:predictions.findByMatchIdWithUser(matchId)){
            if(Boolean.TRUE.equals(p.getScored())) attemptsByUser.merge(p.getUser().getId(),1L,Long::sum);
        }
        var out=new ArrayList<LeaderboardDto>();
        int rank=1;
        for(var s:list){
            int total=s.getTotalPoints();
            int correct=s.getCorrectPredictions();
            long attempts=attemptsByUser.getOrDefault(s.getUser().getId(),0L);
            double accuracy=attempts==0?0.0:(correct*100.0/attempts);
            out.add(new LeaderboardDto(rank++,s.getUser().getName(),total,correct,Math.round(accuracy*10)/10.0));
        }
        return out;
    }
}
