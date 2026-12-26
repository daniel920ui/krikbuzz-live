package com.krikbuzz.controller;

import com.krikbuzz.dto.AuthDtos.*;
import com.krikbuzz.security.AuthRateLimiter;
import com.krikbuzz.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    private final AuthRateLimiter rateLimiter;

    public AuthController(AuthService auth, AuthRateLimiter rateLimiter) {
        this.auth = auth;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/signup")
    public AuthResponse signup(@Valid @RequestBody SignupRequest request, HttpServletRequest servletRequest) {
        rateLimiter.checkAllowed("signup:" + clientKey(servletRequest));
        return auth.signup(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest) {
        rateLimiter.checkAllowed("login:" + clientKey(servletRequest));
        return auth.login(request);
    }

    private static String clientKey(HttpServletRequest request) {
        if (request == null) return "unknown";
        String ip = request.getRemoteAddr();
        return (ip == null || ip.isBlank()) ? "unknown" : ip;
    }
}
