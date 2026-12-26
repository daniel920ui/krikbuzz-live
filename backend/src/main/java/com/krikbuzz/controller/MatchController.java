package com.krikbuzz.controller;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.krikbuzz.dto.ApiDtos;
import com.krikbuzz.dto.ApiDtos.BallsResponse;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.service.MatchService;

@RestController @RequestMapping("/api/matches")
public class MatchController {
    private final MatchRepository matches;
    private final BallRepository balls;
    private final MatchService matchService;
    public MatchController(MatchRepository matches,BallRepository balls,MatchService matchService){this.matches=matches;this.balls=balls;this.matchService=matchService;}
    @GetMapping public List<Map<String,Object>> list(){
        return matches.findAll().stream().map(matchService::getMatch).toList();
    }
    @GetMapping("/{id}") public Map<String,Object> get(@PathVariable String id){return matchService.getMatch(id);}
    @GetMapping("/{id}/scorecard") public Map<String,Object> scorecard(@PathVariable String id){return matchService.getScorecard(id);}
    @GetMapping("/{id}/balls")
    public BallsResponse balls(@PathVariable String id,@RequestParam(defaultValue="0") int since){
        if(since<0) throw new ApiException(422,"since must be zero or greater");
        if(matches.findById(id).isEmpty()) throw new ApiException(404,"Match not found");
        var list=balls.replayByMatchAndSequence(id,since).stream()
                .map(b->new ApiDtos.BallDto(b.getSeq(),id,b.getInning().getInningsNumber(),b.getOverNumber(),b.getBallNumber(),
                        b.getTotalRuns(),b.getWicket()?1:0,b.getAiCommentary(),Boolean.TRUE.equals(b.getAiGenerated())?"GEMINI":"FALLBACK",
                        Boolean.TRUE.equals(b.getLegal()),b.getBatsman(),b.getBowler(),b.getBatsmanRuns())).toList();
        return new BallsResponse(list);
    }
}
