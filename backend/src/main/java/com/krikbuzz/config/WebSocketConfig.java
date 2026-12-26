package com.krikbuzz.config;

import com.krikbuzz.websocket.MatchWebSocketHandler;
import com.krikbuzz.cricket.RealMatchWebSocketHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.*;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {
    private final MatchWebSocketHandler handler;
    private final RealMatchWebSocketHandler realHandler;
    @Value("${app.frontend-url:http://localhost:3000}") private String frontendUrl;
    public WebSocketConfig(MatchWebSocketHandler handler, RealMatchWebSocketHandler realHandler) {
        this.handler = handler;
        this.realHandler = realHandler;
    }
    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry){
        registry.addHandler(handler,"/ws").setAllowedOrigins(frontendUrl,"http://localhost:3000");
        registry.addHandler(realHandler, "/ws/cricket").setAllowedOrigins(frontendUrl, "http://localhost:3000");
    }
}
