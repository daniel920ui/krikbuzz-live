package com.krikbuzz.controller;

import com.krikbuzz.dto.ApiDtos.*;
import com.krikbuzz.entity.User;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.UserRepository;
import com.krikbuzz.service.*;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController @RequestMapping("/api/matches/{id}")
public class InteractionController {
    private final UserRepository users;
    private final PredictionService predictions;
    private final ChatService chat;
    private final AiService ai;
    private final LeaderboardService leaderboard;
    public InteractionController(UserRepository users,PredictionService predictions,ChatService chat,AiService ai,LeaderboardService leaderboard){
        this.users=users;this.predictions=predictions;this.chat=chat;this.ai=ai;this.leaderboard=leaderboard;
    }
    private User current(Authentication auth){
        if(auth==null) throw new ApiException(401,"Authentication required");
        return users.findByEmailIgnoreCase(auth.getName()).orElseThrow(()->new ApiException(401,"Authentication required"));
    }
    @PostMapping("/predictions")
    public Object prediction(@PathVariable String id,@Valid @RequestBody PredictionRequest request,Authentication auth){
        predictions.submit(id,request,current(auth));return java.util.Map.of("status","recorded");
    }
    @GetMapping("/leaderboard")
    public List<LeaderboardDto> leaderboard(@PathVariable String id){return leaderboard.leaderboard(id);}
    @PostMapping("/chat")
    public ChatDto chat(@PathVariable String id,@Valid @RequestBody ChatRequest request,Authentication auth){
        return chat.post(id,request.text(),current(auth));
    }
    @GetMapping("/chat")
    public List<ChatDto> chatHistory(@PathVariable String id){return chat.history(id);}
    @PostMapping("/ask")
    public AnswerResponse ask(@PathVariable String id,@Valid @RequestBody QuestionRequest request){
        return new AnswerResponse(ai.ask(id,request.question()));
    }
}
