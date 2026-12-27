package com.krikbuzz.service;

import com.krikbuzz.dto.ApiDtos.PredictionRequest;
import com.krikbuzz.entity.Prediction;
import com.krikbuzz.entity.PredictionScore;
import com.krikbuzz.entity.User;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PredictionService {
    private final PredictionRepository predictions;
    private final PredictionScoreRepository scores;
    private final MatchRepository matches;
    private final InningRepository innings;
    private final BallRepository balls;
    public PredictionService(PredictionRepository predictions,PredictionScoreRepository scores,MatchRepository matches,
                             InningRepository innings,BallRepository balls){this.predictions=predictions;this.scores=scores;this.matches=matches;this.innings=innings;this.balls=balls;}

    private static final java.util.Set<String> BUCKETS=java.util.Set.of("0-5","6-10","11+");

    @Transactional
    public Prediction submit(String matchId,PredictionRequest request,User user){
        if(request.bucket()==null || !BUCKETS.contains(request.bucket()))
            throw new ApiException(400,"bucket must be one of 0-5, 6-10, 11+");
        var match=matches.findById(matchId).orElseThrow(()->new ApiException(404,"Match not found"));
        var inning=innings.findByMatchIdAndInningsNumber(matchId,request.innings()).orElseThrow(()->new ApiException(404,"Innings not found"));
        if(!"LIVE".equals(match.getStatus()) || !"LIVE".equals(inning.getStatus()))
            throw new ApiException(422,"Predictions are closed for this match");
        int legalBalls=inning.getLegalBalls();
        int currentOver=legalBalls/6;
        boolean hasDeliveryInCurrentOver=balls.findTopByMatchIdOrderBySeqDesc(matchId)
                .map(b->b.getInning()!=null
                        && Integer.valueOf(request.innings()).equals(b.getInning().getInningsNumber())
                        && Integer.valueOf(currentOver).equals(b.getOverNumber()))
                .orElse(false);
        boolean overInProgress=(legalBalls%6)!=0 || hasDeliveryInCurrentOver;
        int openOver=overInProgress?currentOver+1:currentOver;
        if(overInProgress && request.over()==currentOver)
            throw new ApiException(422,"Over has already started; predictions are locked");
        if(request.over()!=openOver)
            throw new ApiException(422,"Predictions are only open for over "+(openOver+1));
        if(predictions.findByUserIdAndMatchIdAndInningsAndOverNumber(user.getId(),matchId,request.innings(),request.over()).isPresent())
            throw new ApiException(409,"Prediction already submitted");
        var p=new Prediction();p.setUser(user);p.setMatch(match);p.setInnings(request.innings());p.setOverNumber(request.over());p.setBucket(request.bucket());
        return predictions.save(p);
    }

    @Transactional
    public void scoreOver(String matchId,int innings,int over){
        var overBalls=balls.findByMatchIdAndInningInningsNumberAndOverNumberOrderBySeqAsc(matchId,innings,over);
        // Scope to the latest contiguous seq block so looped demo games never mix runs from prior cycles.
        int runs=0;
        if(!overBalls.isEmpty()){
            int prevSeq=overBalls.get(overBalls.size()-1).getSeq();
            for(int i=overBalls.size()-1;i>=0;i--){
                var b=overBalls.get(i);
                if(i<overBalls.size()-1 && prevSeq-b.getSeq()>1) break;
                runs+=b.getTotalRuns();
                prevSeq=b.getSeq();
            }
        }
        int actual=runs<=5?0:runs<=10?1:2;
        for(var p:predictions.findByMatchIdAndInningsAndOverNumber(matchId,innings,over)){
            if(Boolean.TRUE.equals(p.getScored())) continue;
            int predicted="0-5".equals(p.getBucket())?0:"6-10".equals(p.getBucket())?1:2;
            int points=actual==predicted?10:Math.abs(actual-predicted)==1?3:0;
            p.setPoints(points);
            p.setScored(true);
            predictions.save(p);
            var score=scores.findByUserIdAndMatchId(p.getUser().getId(),matchId).orElseGet(()->{
                var s=new PredictionScore();s.setUser(p.getUser());var m=matches.findById(matchId).orElseThrow();s.setMatch(m);return s;
            });
            score.setTotalPoints(score.getTotalPoints()+points);
            if(points==10) score.setCorrectPredictions(score.getCorrectPredictions()+1);
            score.setUpdatedAt(java.time.Instant.now());
            scores.save(score);
        }
    }
}
