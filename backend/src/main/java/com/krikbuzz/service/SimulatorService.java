package com.krikbuzz.service;

import java.util.Map;
import java.util.Random;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import com.krikbuzz.dto.ApiDtos.BallDto;
import com.krikbuzz.entity.Ball;
import com.krikbuzz.entity.Inning;
import com.krikbuzz.entity.Match;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.websocket.MatchWebSocketHandler;

@Service
public class SimulatorService implements ApplicationRunner {
    private final MatchRepository matches;
    private final InningRepository innings;
    private final BallRepository balls;
    private final MatchWebSocketHandler socket;
    private final AiService ai;
    private final PredictionService predictions;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactionTemplate;
    private final Object lock=new Object();
    private final Random random=new Random();
    private static final Map<String,String[]> BATSMEN=Map.of(
            "India",BattingOrder.forTeam("India"),
            "Australia",BattingOrder.forTeam("Australia"));
    private static final Map<String,String[]> BOWLERS=Map.of(
            "India",new String[]{"J. Bumrah","M. Shami","R. Jadeja","K. Yadav","A. Patel"},
            "Australia",new String[]{"P. Cummins","J. Hazlewood","M. Starc","A. Zampa","G. Maxwell"});
    private static final String FALLBACK_BATSMEN=BattingOrder.FALLBACK;
    private static final String FALLBACK_BOWLER="J. Bumrah";
    private volatile boolean running=true;
    @Value("${app.simulator.enabled:true}") private boolean simulatorEnabled;

    public SimulatorService(MatchRepository matches,InningRepository innings,BallRepository balls,
                            MatchWebSocketHandler socket,AiService ai,PredictionService predictions,
                            ApplicationEventPublisher events,PlatformTransactionManager transactionManager){
        this.matches=matches;this.innings=innings;this.balls=balls;this.socket=socket;this.ai=ai;
        this.predictions=predictions;this.events=events;
        this.transactionTemplate=new TransactionTemplate(transactionManager);
    }
    @Override public void run(ApplicationArguments args){
        if(!simulatorEnabled)return;
        seed();
        running=true;
    }

    public void seed(){
        if(!simulatorEnabled)return;
        synchronized(lock){
            transactionTemplate.executeWithoutResult(status->seedInternal());
        }
    }

    private void seedInternal(){
        var match=matches.findById("demo").orElseGet(()->{
            var m=new Match();m.setId("demo");m.setTeamA("India");m.setTeamB("Australia");m.setStatus("LIVE");m.setCurrentInnings(1);return matches.save(m);
        });
        if(innings.findByMatchIdAndInningsNumber("demo",1).isEmpty()){
            var i=new Inning();i.setMatch(match);i.setInningsNumber(1);i.setBattingTeam(match.getTeamA());innings.save(i);
        }
        if("INNINGS_BREAK".equals(match.getStatus()) || "COMPLETED".equals(match.getStatus())){
            match.setStatus("LIVE");
            matches.save(match);
        }
        var current=innings.findByMatchIdAndInningsNumber("demo",match.getCurrentInnings()).orElse(null);
        if(current!=null && !"LIVE".equals(current.getStatus())){
            current.setTotalRuns(0);current.setWickets(0);current.setLegalBalls(0);current.setStatus("LIVE");
            innings.save(current);
        }
    }

    @Scheduled(fixedDelay=2500, initialDelay=2500)
    public void tick(){if(running && simulatorEnabled) generate(); }

    public void generate(){
        if (!simulatorEnabled) return;
        synchronized(lock){
            transactionTemplate.executeWithoutResult(status->generateInTransaction());
        }
    }

    /** Replays the current innings cycle to find which batsman is on strike for the next delivery. */
    private String strikerFor(Match match,Inning inning,String[] battingOrder){
            // A freshly reset innings cycle has no deliveries yet (all counters zero): the opener faces.
            int runs=inning.getTotalRuns()==null?0:inning.getTotalRuns();
            int wickets=inning.getWickets()==null?0:inning.getWickets();
            int legal=inning.getLegalBalls()==null?0:inning.getLegalBalls();
            if(runs==0 && wickets==0 && legal==0 && battingOrder.length>0) return battingOrder[0];
            var cycleBalls=currentCycleBalls(match.getId(),inning.getInningsNumber());
            var state=BattingState.replay(java.util.Arrays.asList(battingOrder),cycleBalls);
            String striker=state.striker();
            if(striker!=null && !striker.isBlank()) return striker;
            // Vacant striker end (batting order exhausted): fall back to the next not-out batsman.
            for(var batter:state.batters()){ if(!batter.out) return batter.name; }
            return battingOrder[0];
    }

    /** Persisted deliveries of the latest contiguous seq block for the given innings. */
    private java.util.List<Ball> currentCycleBalls(String matchId,int inningsNumber){
            var innings=balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc(matchId,inningsNumber);
            if(innings.isEmpty()) return java.util.List.of();
            int start=innings.size()-1;
            int prevSeq=innings.get(start).getSeq();
            for(int i=start-1;i>=0;i--){
                int curSeq=innings.get(i).getSeq();
                if(prevSeq-curSeq>1) break;
                start=i;
                prevSeq=curSeq;
            }
            return innings.subList(start,innings.size());
    }

    /**
     * Over index for the next delivery. Derived from legal deliveries only, so wides and no-balls
     * never advance the over and the next legal delivery after the sixth starts the next over.
     */
    public static int overNumberFor(int legalBalls){
            return Math.max(0,legalBalls)/6;
    }

    /** Legal ball number (1-6) for the next delivery. Extras do not increment the legal ball count. */
    public static int ballNumberFor(int legalBalls){
            return (Math.max(0,legalBalls)%6)+1;
    }

    private void generateInTransaction(){
            seedInternal();
            var match=matches.findByIdForUpdate("demo").orElseThrow();
            if (!"demo".equals(match.getId())) return;
            var inning=innings.findByMatchIdAndInningsNumber("demo",match.getCurrentInnings()).orElseThrow();
            if(!"LIVE".equals(inning.getStatus())) return;
            int seq=balls.findTopByMatchIdOrderBySeqDesc("demo").map(Ball::getSeq).orElse(0)+1;
            int legalBalls=inning.getLegalBalls()==null?0:inning.getLegalBalls();
            int ballNumber=ballNumberFor(legalBalls);
            int overNumber=overNumberFor(legalBalls);
            int roll=random.nextInt(100);
            int batsmanRuns; int extras=0; boolean wicket=false; boolean legal=true;
            // Realistic T20 delivery distribution (~1.3 runs/ball, ~7.8 RPO) including dot balls.
            if(roll<3){extras=1; batsmanRuns=0; legal=false;}       // Wide (3%)
            else if(roll<5){extras=1; batsmanRuns=0; legal=false;}  // No-ball (2%)
            else if(roll<10){wicket=true; batsmanRuns=0;}           // Wicket (5%)
            else if(roll<42){batsmanRuns=0;}                        // Dot ball (32%)
            else if(roll<70){batsmanRuns=1;}                        // Single (28%)
            else if(roll<82){batsmanRuns=2;}                        // Two (12%)
            else if(roll<84){batsmanRuns=3;}                        // Three (2%)
            else if(roll<95){batsmanRuns=4;}                        // Four (11%)
            else batsmanRuns=6;                                     // Six (5%)
            int total=batsmanRuns+extras;
            String battingTeam=inning.getBattingTeam();
            String bowlingTeam=battingTeam.equals(match.getTeamA())?match.getTeamB():match.getTeamA();
            String[] batsmen=BATSMEN.getOrDefault(battingTeam,new String[]{FALLBACK_BATSMEN});
            String[] bowlers=BOWLERS.getOrDefault(bowlingTeam,new String[]{FALLBACK_BOWLER});
            // Attribute the delivery to the batsman actually on strike, derived from the persisted
            // deliveries of the current innings cycle (respecting strike rotation, over changes and
            // wicket replacements).
            String batsman=strikerFor(match,inning,batsmen);
            String bowler=bowlers[overNumber%bowlers.length];
            var ball=new Ball();ball.setMatch(match);ball.setInning(inning);ball.setSeq(seq);
            ball.setOverNumber(overNumber);ball.setBallNumber(ballNumber);ball.setBatsmanRuns(batsmanRuns);
            ball.setExtras(extras);ball.setTotalRuns(total);ball.setWicket(wicket);ball.setLegal(legal);
            ball.setBatsman(batsman);ball.setBowler(bowler);
            String fallback=wicket?"A wicket! "+battingTeam+" lose "+batsman+".":total>=4?
                    "That's a brilliant boundary from "+batsman+"!" : extras>0?"An extra is added to the total.":"A measured delivery from "+bowler+".";
            ball.setAiCommentary(fallback);
            ball.setAiGenerated(false);
            balls.saveAndFlush(ball);
            inning.setTotalRuns(inning.getTotalRuns()+total);
            if(wicket) inning.setWickets(inning.getWickets()+1);
            if(legal) inning.setLegalBalls(inning.getLegalBalls()+1);
            int scoredInnings=inning.getInningsNumber();
            innings.save(inning);
            // All out when the batting order is exhausted (last batsman dismissed), or 20 overs.
            int allOutWickets=Math.max(1,batsmen.length-1);
            if(inning.getWickets()>=allOutWickets || inning.getLegalBalls()>=120){
                inning.setStatus("COMPLETE");
                innings.save(inning);
                if(match.getCurrentInnings()==1){
                    var i2=innings.findByMatchIdAndInningsNumber("demo",2).orElseGet(()->{
                        var inning2=new Inning();inning2.setMatch(match);inning2.setInningsNumber(2);inning2.setBattingTeam(match.getTeamB());return inning2;
                    });
                    i2.setStatus("LIVE");i2.setTotalRuns(0);i2.setWickets(0);i2.setLegalBalls(0);innings.save(i2);
                    match.setCurrentInnings(2);
                    match.setStatus("LIVE");
                } else {
                    // Start a fresh match cycle for continuous demo while preserving ball seq monotonicity.
                    var i1=innings.findByMatchIdAndInningsNumber("demo",1).orElseThrow();
                    i1.setTotalRuns(0);i1.setWickets(0);i1.setLegalBalls(0);i1.setStatus("LIVE");
                    innings.save(i1);
                    var i2=innings.findByMatchIdAndInningsNumber("demo",2).orElseThrow();
                    i2.setTotalRuns(0);i2.setWickets(0);i2.setLegalBalls(0);i2.setStatus("COMPLETE");
                    innings.save(i2);
                    match.setCurrentInnings(1);
                    match.setStatus("LIVE");
                }
            }
            matches.save(match);
            var dto=new BallDto(seq,"demo",scoredInnings,overNumber,ballNumber,total,wicket?1:0,fallback,"FALLBACK",
                    legal,batsman,bowler,batsmanRuns);
            events.publishEvent(new BallCommittedEvent(seq, fallback, match.getId(), ball, scoredInnings, dto));
            if(legal && (inning.getLegalBalls()%6)==0) predictions.scoreOver("demo",scoredInnings,overNumber);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onBallCommitted(BallCommittedEvent event){
        socket.broadcast(event.matchId(), event.dto());
        ai.generateCommentaryAsync(event.seq(), event.fallback(), event.matchId(), event.ball(), event.inningsNumber());
    }

    public record BallCommittedEvent(int seq, String fallback, String matchId, Ball ball, int inningsNumber, BallDto dto) {}
    public MapStatus status(){return new MapStatus(running,balls.findTopByMatchIdOrderBySeqDesc("demo").map(Ball::getSeq).orElse(0));}
    public void setRunning(boolean value){running=value;}
    public record MapStatus(boolean running,int lastSeq){}
}
