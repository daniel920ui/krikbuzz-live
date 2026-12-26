package com.krikbuzz.controller;

import com.krikbuzz.service.SimulatorService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController @RequestMapping("/api/matches/{id}/simulate")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {
    private final SimulatorService simulator;
    public AdminController(SimulatorService simulator){this.simulator=simulator;}
    @PostMapping
    public Map<String,Object> simulate(@PathVariable String id){
        if(!"demo".equals(id)) return Map.of("status","unsupported");
        simulator.generate();
        return Map.of("status","delivery generated");
    }
    @GetMapping
    public Map<String,Object> status(@PathVariable String id){
        if(!"demo".equals(id)) return Map.of("running",false,"lastSeq",0);
        var s=simulator.status();
        return Map.of("running",s.running(),"lastSeq",s.lastSeq());
    }
    @PostMapping("/stop")
    public Map<String,Object> stop(@PathVariable String id){if(!"demo".equals(id)) return Map.of("status","unsupported");simulator.setRunning(false);return Map.of("running",false);}
    @PostMapping("/start")
    public Map<String,Object> start(@PathVariable String id){if(!"demo".equals(id)) return Map.of("status","unsupported");simulator.setRunning(true);return Map.of("running",true);}
}
