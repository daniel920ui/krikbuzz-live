package com.krikbuzz.controller;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.krikbuzz.service.AiService;
@RestController
public class HealthController {
    private final AiService ai;
    public HealthController(AiService ai){this.ai=ai;}
    @GetMapping("/api/health") public Map<String,String> health(){return Map.of("status","ok");}
    @GetMapping("/api/diagnostics/gemini") public Map<String,Object> gemini(){return ai.diagnostics();}
}
