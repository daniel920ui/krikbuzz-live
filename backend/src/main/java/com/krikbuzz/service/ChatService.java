package com.krikbuzz.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.krikbuzz.dto.ApiDtos.ChatDto;
import com.krikbuzz.entity.ChatMessage;
import com.krikbuzz.entity.User;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.ChatMessageRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.websocket.MatchWebSocketHandler;

@Service
public class ChatService {
    private final ChatMessageRepository messages;
    private final MatchRepository matches;
    private final MatchWebSocketHandler socket;
    private final AiService ai;
    private final Map<UUID,List<Long>> windows=new ConcurrentHashMap<>();
    private final Set<String> blocked=Set.of("idiot","stupid","abuse","hate","scam");
    public ChatService(ChatMessageRepository messages,MatchRepository matches,MatchWebSocketHandler socket,AiService ai){
        this.messages=messages;this.matches=matches;this.socket=socket;this.ai=ai;
    }
    public ChatDto post(String matchId,String text,User user){
        text=text.trim();
        if(text.isBlank() || text.length()>500) throw new ApiException(422,"Message must be between 1 and 500 characters");
        var match=matches.findById(matchId).orElseThrow(()->new ApiException(404,"Match not found"));
        // Enforce rate limit BEFORE external AI moderation to prevent quota exhaustion and remove stale user entries.
        long now=System.currentTimeMillis();
        var timestamps=windows.computeIfAbsent(user.getId(),k->new ArrayList<>());
        synchronized(timestamps){
            timestamps.removeIf(t->now-t>10000);
            if(timestamps.size()>=5) throw new ApiException(429,"Too many messages. Please wait 10 seconds.");
            timestamps.add(now);
        }
        if(windows.size()>1000) windows.entrySet().removeIf(e->{synchronized(e.getValue()){e.getValue().removeIf(t->now-t>10000);return e.getValue().isEmpty();}});
        String lower=text.toLowerCase(Locale.ROOT);
        for(String word:blocked) if(lower.contains(word)) throw new ApiException(422,"Message rejected by local moderation");
        // Perform Gemini moderation outside any DB transaction so connections are never held during HTTP calls.
        var moderation=ai.moderate(text);
        if(!moderation.safe()) throw new ApiException(422,"Message rejected by "+("GEMINI".equals(moderation.source())?"AI moderation":"moderation fallback"));
        var message=new ChatMessage();message.setUser(user);message.setMatch(match);message.setMessage(text);
        message=messages.save(message);
        var dto=new ChatDto(message.getId().toString(),user.getName(),text,message.getCreatedAt().toString());
        socket.broadcastObject(matchId,Map.of("type","chat","id",dto.id(),"username",dto.username(),"text",dto.text(),"createdAt",dto.createdAt()));
        return dto;
    }
    @Transactional(readOnly=true)
    public List<ChatDto> history(String matchId){
        if(matches.findById(matchId).isEmpty()) throw new ApiException(404,"Match not found");
        var all=messages.findWithUsersByMatchId(matchId);
        var list=new ArrayList<>(all.size()>100?all.subList(0,100):all);
        Collections.reverse(list);
        return list.stream().map(m->new ChatDto(m.getId().toString(),m.getUser().getName(),m.getMessage(),m.getCreatedAt().toString())).toList();
    }
}
