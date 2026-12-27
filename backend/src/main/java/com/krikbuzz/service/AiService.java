package com.krikbuzz.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.krikbuzz.dto.ApiDtos.BallDto;
import com.krikbuzz.entity.Ball;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.websocket.MatchWebSocketHandler;

@Service
public class AiService {
    private static final Logger log=LoggerFactory.getLogger(AiService.class);
    private final String apiKey;
    private final String model;
    private final WebClient geminiClient;
    private final BallRepository balls;
    private final InningRepository innings;
    private final MatchRepository matches;
    private final MatchWebSocketHandler socket;
    private final AtomicInteger lastStatus=new AtomicInteger(-1);
    private final AtomicReference<Instant> lastSuccess=new AtomicReference<>();
    private final AtomicReference<String> lastErrorCategory=new AtomicReference<>("NONE");
    private final AtomicLong geminiRequests=new AtomicLong();
    private final AtomicLong geminiSuccesses=new AtomicLong();
    private final AtomicLong geminiFailures=new AtomicLong();
    private final AtomicLong fallbacks=new AtomicLong();
    private final AtomicLong totalLatencyMs=new AtomicLong();
    private final AtomicLong maxLatencyMs=new AtomicLong();
    private final ConcurrentHashMap<String,Boolean> inFlight=new ConcurrentHashMap<>();
    private final AtomicReference<Instant> geminiCooldownUntil = new AtomicReference<>();

    public AiService(@Value("${gemini.api-key:}") String apiKey,
                     @Value("${gemini.model:gemini-2.0-flash}") String model,
                     BallRepository balls,InningRepository innings,MatchRepository matches,
                     MatchWebSocketHandler socket){
        this.apiKey=apiKey;this.model=model;this.balls=balls;this.innings=innings;this.matches=matches;this.socket=socket;
        this.geminiClient=WebClient.create("https://generativelanguage.googleapis.com");
    }

    @Async
    @org.springframework.transaction.annotation.Transactional
    public void generateCommentaryAsync(int seq,String fallback,String matchId,Ball ball,int inningsNumber){
        String requestKey=matchId+":"+seq;
        if(inFlight.putIfAbsent(requestKey,Boolean.TRUE)!=null) return;
        try{
        if (inCooldown()) {
            fallbacks.incrementAndGet();
            markFallback("RATE_LIMIT_COOLDOWN", ball, fallback);
            return;
        }
        if(apiKey==null || apiKey.isBlank()){
            lastStatus.set(0);lastErrorCategory.set("MISSING_API_KEY");fallbacks.incrementAndGet();
            log.warn("Gemini commentary skipped: missing API key; model={}",model);
            markFallback("MISSING_API_KEY",ball,fallback);return;
        }
        geminiRequests.incrementAndGet();
        long started=System.nanoTime();
        String prompt="Write exactly one factual, concise cricket commentary sentence using only this event. Runs: "
                +ball.getTotalRuns()+", wicket: "+ball.getWicket()+", extras: "+ball.getExtras()+".";
        try{
            String text=generateText(prompt,Duration.ofSeconds(8));
            if(text==null || text.isBlank()) throw new InvalidGeminiResponseException();
            String commentary=text.trim().replace("\n"," ");
            commentary=commentary.substring(0,Math.min(commentary.length(),240));
            long elapsedMs=(System.nanoTime()-started)/1_000_000;
            totalLatencyMs.addAndGet(elapsedMs);
            maxLatencyMs.accumulateAndGet(elapsedMs,Math::max);
            updatePersistedCommentary(ball,commentary,true);
            geminiSuccesses.incrementAndGet();
            lastSuccess.set(Instant.now());lastErrorCategory.set("NONE");
            log.info("Gemini commentary generated: model={}, status={}, success=true",model,lastStatus.get());
            socket.broadcast(matchId,new BallDto(seq,matchId,inningsNumber,ball.getOverNumber(),
                    ball.getBallNumber(),ball.getTotalRuns(),ball.getWicket()?1:0,commentary,"GEMINI",
                    Boolean.TRUE.equals(ball.getLegal()),ball.getBatsman(),ball.getBowler(),ball.getBatsmanRuns()));
        }catch(InvalidGeminiResponseException e){
            recordFailure();markFallback("INVALID_RESPONSE",ball,fallback);log.warn("Gemini commentary fallback: model={}, category=INVALID_RESPONSE",model);
        }catch(GeminiHttpException e){
            int status=e.status;lastStatus.set(status);lastErrorCategory.set(errorCategory(status));
            if (status == 429) startCooldown();
            // Provider error text is untrusted and may echo request data; keep it out of logs.
            log.error("Gemini API ERROR: status={}, providerStatus={}", status, e.providerStatus);
            recordFailure();markFallback(lastErrorCategory.get(),ball,fallback);
        }catch(WebClientResponseException e){
            int status=e.getStatusCode().value();lastStatus.set(status);lastErrorCategory.set(errorCategory(status));
            if (status == 429) startCooldown();
            log.warn("Gemini commentary failed: model={}, status={}, category={}",model,status,lastErrorCategory.get());
            recordFailure();markFallback(lastErrorCategory.get(),ball,fallback);
        }catch(Exception e){
            lastStatus.set(-1);lastErrorCategory.set("NETWORK_ERROR");
            recordFailure();log.warn("Gemini commentary failed: model={}, category=NETWORK_ERROR",model);markFallback("NETWORK_ERROR",ball,fallback);
        }finally{inFlight.remove(requestKey);}
        }catch(Exception unexpected){inFlight.remove(requestKey);log.warn("Gemini commentary task failed unexpectedly: model={}, category=TASK_ERROR",model);recordFailure();markFallback("TASK_ERROR",ball,fallback);}
    }

    /** Returns an optional explanation; never changes provider scores, and keeps local fallback available. */
    public String generateRealMatchInsight(String verifiedPrompt) {
        if (apiKey == null || apiKey.isBlank() || inCooldown()) return null;
        try {
            String generated = generateText(verifiedPrompt + "\nReturn at most two short sentences of explanation only.", Duration.ofSeconds(5));
            return generated == null ? null : generated.trim();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean inCooldown() {
        Instant until = geminiCooldownUntil.get();
        return until != null && Instant.now().isBefore(until);
    }

    private void startCooldown() {
        var until = Instant.now().plusSeconds(60);
        geminiCooldownUntil.accumulateAndGet(until, (current, next) ->
                current == null || next.isAfter(current) ? next : current);
    }

    private void recordFailure(){
        geminiFailures.incrementAndGet();fallbacks.incrementAndGet();
    }

    private void updatePersistedCommentary(Ball detached,String commentary,boolean generated){
        if(detached.getId()==null) return;
        balls.findById(detached.getId()).ifPresent(persisted->{
            if(Boolean.TRUE.equals(persisted.getAiGenerated())) return;
            persisted.setAiCommentary(commentary);persisted.setAiGenerated(generated);balls.saveAndFlush(persisted);
        });
    }

    private void markFallback(String category,Ball ball,String fallback){
        log.warn("Fallback persisted: category={}, matchSeq={}",category,ball.getSeq());
        if(ball.getId()==null) return;
        balls.findById(ball.getId()).ifPresent(persisted->{
            if(!Boolean.TRUE.equals(persisted.getAiGenerated())){
                persisted.setAiCommentary(fallback);persisted.setAiGenerated(false);balls.saveAndFlush(persisted);
            }
        });
    }

    private String generateText(String prompt,Duration timeout){
        if(apiKey==null || apiKey.isBlank()) return null;
        Map body=Map.of("contents",List.of(Map.of("parts",List.of(Map.of("text",prompt)))));
        Map response=geminiClient.post()
                .uri("/v1beta/models/{model}:generateContent",model)
                .header("x-goog-api-key",apiKey)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchangeToMono(httpResponse->{
                    lastStatus.set(httpResponse.statusCode().value());
                    if(httpResponse.statusCode().is2xxSuccessful()) return httpResponse.bodyToMono(Map.class);
                    return httpResponse.bodyToMono(Map.class)
                            .map(error->{
                                Object provider=(error.get("error") instanceof Map<?,?> value)?value:error;
                                return Map.of("providerError",provider);
                            });
                })
                .block(timeout);
        if(response==null) throw new InvalidGeminiResponseException();
        if(response.containsKey("providerError")){
            Object provider=response.get("providerError");
            String providerStatus=null;
            if(provider instanceof Map<?,?> error){providerStatus=error.get("status") instanceof String value?value:null;}
            String providerMessage = "Unknown Gemini API error";

if (provider instanceof Map<?,?> error && error.get("message") != null) {
    String detail = String.valueOf(error.get("message"));
    providerMessage = detail.length() > 300 ? detail.substring(0, 300) : detail;
}
if (lastStatus.get() == 429) startCooldown();

throw new GeminiHttpException(
    lastStatus.get(),
    providerStatus,
    providerMessage
);
        }
        String text=parseText(response);
        if(text==null || text.isBlank()) throw new InvalidGeminiResponseException();
        return text;
    }

    private String parseText(Map response){
        try{
            var candidates=(List<Map>)response.get("candidates");
            if(candidates==null || candidates.isEmpty()) return null;
            var content=(Map)candidates.get(0).get("content");
            var parts=(List<Map>)content.get("parts");
            if(parts==null || parts.isEmpty()) return null;
            return (String)parts.get(0).get("text");
        }catch(Exception e){return null;}
    }

    public ModerationResult moderate(String text){
        if(apiKey==null || apiKey.isBlank() || inCooldown()) return new ModerationResult(true,"LOCAL_FALLBACK");
        long started=System.nanoTime();
        geminiRequests.incrementAndGet();
        try{
            String prompt="Classify this chat message as SAFE or UNSAFE. Return exactly one word: SAFE or UNSAFE. Message: "+text;
            String textResponse=generateText(prompt,Duration.ofSeconds(5));
            long elapsedMs=(System.nanoTime()-started)/1_000_000;
            totalLatencyMs.addAndGet(elapsedMs);
            maxLatencyMs.accumulateAndGet(elapsedMs,Math::max);
            String classification=textResponse==null?"":textResponse.trim().toUpperCase(java.util.Locale.ROOT);
            boolean safe=!classification.contains("UNSAFE");
            geminiSuccesses.incrementAndGet();
            lastSuccess.set(Instant.now());lastErrorCategory.set("NONE");
            log.info("Gemini moderation completed: model={}, status={}, success=true",model,lastStatus.get());
            return new ModerationResult(safe,"GEMINI");
        }catch(Exception e){
            geminiFailures.incrementAndGet();
            lastErrorCategory.set("MODERATION_FALLBACK");
            log.warn("Gemini moderation unavailable: model={}, category=MODERATION_FALLBACK",model);
            return new ModerationResult(true,"LOCAL_FALLBACK");
        }
    }

    public record ModerationResult(boolean safe,String source){}

    private String errorCategory(int status){
        if(status==401 || status==403) return "AUTHENTICATION";
        if(status==404) return "MODEL_NOT_FOUND";
        if(status==429) return "RATE_LIMIT";
        if(status>=500) return "PROVIDER_SERVER_ERROR";
        return "HTTP_ERROR";
    }

    public String ask(String matchId,String question){
        var match=matches.findById(matchId).orElseThrow(()->new com.krikbuzz.exception.ApiException(404,"Match not found"));
        var inning=innings.findByMatchIdAndInningsNumber(matchId,match.getCurrentInnings()).orElse(null);
        if(inning==null) return "I don't have enough match data to answer that question.";
        String q=question.toLowerCase(java.util.Locale.ROOT);
        boolean supported=q.contains("score") || q.contains("run") || q.contains("wicket") || q.contains("out") ||
                q.contains("over") || q.contains("top scorer") || q.contains("highest individual") || q.contains("who scored the most");
        // Substring "out" also appears in words like "about"/"without"; require a word boundary for the wicket intent.
        boolean wicketWord=java.util.regex.Pattern.compile("\\bout\\b|\\bouts\\b").matcher(q).find();
        String databaseAnswer=localAskFallback(matchId,match.getCurrentInnings(),inning,question,wicketWord);
        if(!supported) return "I can only answer questions about the current score, wickets, completed overs, run rate, or batsman totals in the stored match data.";
        if(apiKey==null || apiKey.isBlank() || inCooldown()) return databaseAnswer;
        try{
            int legal=inning.getLegalBalls();
            double rr=legal==0?0.0:inning.getTotalRuns()/((double)legal/6.0);
            String verifiedFacts=String.format(java.util.Locale.ROOT,
                    "Teams: %s vs %s; Innings: %d; Score: %d/%d; Overs: %s; Run rate: %.2f; Verified fact: %s",
                    match.getTeamA(),match.getTeamB(),match.getCurrentInnings(),
                    inning.getTotalRuns(),inning.getWickets(),MatchService.formatOvers(legal),rr,databaseAnswer);
            String prompt="Answer the cricket fan's question in one concise, factual sentence using ONLY these verified database facts. "
                    +"Do NOT invent, add, predict, or alter any numbers, players, or statistics.\nFacts: "+verifiedFacts
                    +"\nQuestion: "+question;
            geminiRequests.incrementAndGet();
            String generated=generateText(prompt,Duration.ofSeconds(5));
            if(generated==null || generated.isBlank()) return databaseAnswer;
            geminiSuccesses.incrementAndGet();
            lastSuccess.set(Instant.now());
            lastErrorCategory.set("NONE");
            return generated.trim().replace("\n"," ");
        }catch(GeminiHttpException e){
            lastStatus.set(e.status);
            lastErrorCategory.set(errorCategory(e.status));
            if(e.status==429) startCooldown();
            recordFailure();
            return databaseAnswer;
        }catch(RuntimeException e){
            lastStatus.set(-1);
            lastErrorCategory.set("ASK_FALLBACK");
            recordFailure();
            return databaseAnswer;
        }
    }

    private String localAskFallback(String matchId,int inningsNumber,com.krikbuzz.entity.Inning inning,String question,boolean wicketWord){
        String q=question.toLowerCase(java.util.Locale.ROOT);
        var inningsBalls=latestContiguousBlock(balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc(matchId,inningsNumber));
        if(q.contains("top scorer") || q.contains("highest individual") || q.contains("who scored the most")){
            var totals=new java.util.LinkedHashMap<String,Integer>();
            for(var ball:inningsBalls){
                String batsman=ball.getBatsman();
                Integer batsmanRuns=ball.getBatsmanRuns();
                int runs=batsmanRuns==null?0:batsmanRuns;
                totals.merge(batsman==null||batsman.isBlank()?"Unknown batsman":batsman,runs,Integer::sum);
            }
            if(totals.isEmpty()) return "I don't have enough ball data to identify the top scorer.";
            var top=totals.entrySet().stream().filter(e->e.getValue()>0).max(java.util.Map.Entry.comparingByValue()).orElse(null);
            if(top==null) return "No runs have been scored by a named batsman in the available ball data.";
            return top.getKey()+" has scored "+top.getValue()+" runs, the highest individual total in the available ball data.";
        }
        // More specific intents first: "run rate" contains "run", "last over" contains "over".
        if(q.contains("run rate") || q.contains("current rr")){
            int legal=inning.getLegalBalls();
            double rr=legal==0?0.0:inning.getTotalRuns()/((double)legal/6.0);
            return String.format(java.util.Locale.ROOT,"The current run rate is %.2f runs per over.",rr);
        }
        if(q.contains("last over") || q.contains("previous over") || q.contains("last completed over") || q.contains("what happened in the last")){
            int over=Math.max(0,inning.getLegalBalls()/6-(inning.getLegalBalls()%6==0?1:0));
            var last=balls.findByMatchIdAndInningInningsNumberAndOverNumberOrderBySeqAsc(matchId,inningsNumber,over);
            // Only count deliveries from the current cycle (latest contiguous seq block) so looped demo games don't mix.
            var active=latestContiguousBlock(last);
            if(active.isEmpty()) return "I don't have enough match data to answer that question.";
            last=active;
            int runs=last.stream().mapToInt(Ball::getTotalRuns).sum();
            return "Over "+over+" had "+runs+" run"+(runs==1?"":"s")+".";
        }
        if(q.contains("wicket") || wicketWord ) return "The current innings has "+inning.getWickets()+" wicket"+(inning.getWickets()==1?"":"s")+".";
        if(q.contains("score") || q.contains("how many runs") || q.matches(".*\\bruns\\b.*")) return "The score is "+inning.getTotalRuns()+" runs for "+inning.getWickets()+" wicket"+(inning.getWickets()==1?"":"s")+".";
        if(q.contains("overs") || q.contains("completed over") || q.contains("how many over")){
            int legal=inning.getLegalBalls();
            return MatchService.formatOvers(legal)+" overs have been completed.";
        }
        // "how many overs / runs / wickets" questions that mention runs only, fall through to score.
        return "I don't have enough match data to answer that question.";
    }

    /** Latest contiguous seq block: isolates the current demo cycle from older looped deliveries. */
    private static java.util.List<Ball> latestContiguousBlock(java.util.List<Ball> list){
        if(list==null || list.isEmpty()) return java.util.List.of();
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

    public Map<String,Object> diagnostics(){
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("apiKeyConfigured",apiKey!=null && !apiKey.isBlank());
        result.put("modelConfigured",model);
        result.put("lastGeminiRequestStatus",lastStatus.get());
        result.put("lastSuccessfulGenerationTime",lastSuccess.get()==null?null:lastSuccess.get().toString());
        result.put("lastErrorCategory",lastErrorCategory.get());
        result.put("geminiRequestsTriggered",geminiRequests.get());
        result.put("geminiSuccessfulResponses",geminiSuccesses.get());
        result.put("geminiFailures",geminiFailures.get());
        result.put("fallbackCount",fallbacks.get());
        result.put("averageLatencyMs",geminiSuccesses.get()==0?0:totalLatencyMs.get()/geminiSuccesses.get());
        result.put("maximumLatencyMs",maxLatencyMs.get());
        return result;
    }
    private static class InvalidGeminiResponseException extends RuntimeException {
}

  private static class GeminiHttpException extends RuntimeException {
    private final int status;
    private final String providerStatus;

    GeminiHttpException(int status, String providerStatus, String message) {
        super(message);
        this.status = status;
        this.providerStatus = providerStatus;
    }
}
}
