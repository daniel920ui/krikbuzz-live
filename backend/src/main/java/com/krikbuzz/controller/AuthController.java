package com.krikbuzz.controller;
import com.krikbuzz.dto.AuthDtos.*;
import com.krikbuzz.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    public AuthController(AuthService auth){this.auth=auth;}
    @PostMapping("/signup") public AuthResponse signup(@Valid @RequestBody SignupRequest request){return auth.signup(request);}
    @PostMapping("/login") public AuthResponse login(@Valid @RequestBody LoginRequest request){return auth.login(request);}
}
