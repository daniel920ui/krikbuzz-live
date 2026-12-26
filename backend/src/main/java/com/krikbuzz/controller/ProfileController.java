package com.krikbuzz.controller;

import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.PredictionRepository;
import com.krikbuzz.repository.PredictionScoreRepository;
import com.krikbuzz.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.HashMap;

@RestController
@RequestMapping("/api/profile")
public class ProfileController {
    private final UserRepository users;
    private final PredictionRepository predictions;
    private final PredictionScoreRepository scores;

    public ProfileController(UserRepository users,PredictionRepository predictions,PredictionScoreRepository scores) {
        this.users=users;
        this.predictions=predictions;
        this.scores=scores;
    }

    @GetMapping
    public Map<String,Object> profile(Authentication authentication) {
        if(authentication==null) throw new ApiException(401,"Authentication required");
        var user=users.findByEmailIgnoreCase(authentication.getName())
                .orElseThrow(()->new ApiException(401,"Authentication required"));
        var history=predictions.findByUserIdWithMatch(user.getId()).stream()
                .map(p->{
                    var item=new HashMap<String,Object>();
                    item.put("matchId",p.getMatch().getId());
                    item.put("innings",p.getInnings());
                    item.put("over",p.getOverNumber());
                    item.put("bucket",p.getBucket());
                    Integer points=p.getPoints();
                    if(points==null) item.put("points",0);
                    else item.put("points",points);
                    return item;
                })
                .toList();
        var totalPoints=scores.sumTotalPointsByUserId(user.getId());
        return Map.of("id",user.getId().toString(),"name",user.getName(),"email",user.getEmail(),
                "role",user.getRole().name(),"totalPoints",totalPoints,"predictions",history);
    }
}
