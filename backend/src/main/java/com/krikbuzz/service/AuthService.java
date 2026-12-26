package com.krikbuzz.service;

import com.krikbuzz.dto.AuthDtos.*;
import com.krikbuzz.entity.Role;
import com.krikbuzz.entity.User;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.UserRepository;
import com.krikbuzz.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwt;
    public AuthService(UserRepository users,PasswordEncoder passwordEncoder,JwtService jwt){
        this.users=users;this.passwordEncoder=passwordEncoder;this.jwt=jwt;
    }
    @Transactional
    public AuthResponse signup(SignupRequest request){
        String email=request.email().trim().toLowerCase();
        if(users.findByEmailIgnoreCase(email).isPresent()) throw new ApiException(409,"Email already registered");
        var user=new User();
        user.setName(request.name().trim());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(Role.FAN);
        users.save(user);
        return response(user);
    }
    public AuthResponse login(LoginRequest request){
        var user=users.findByEmailIgnoreCase(request.email().trim().toLowerCase())
                .orElseThrow(()->new ApiException(401,"Invalid email or password"));
        if(!passwordEncoder.matches(request.password(),user.getPasswordHash()))
            throw new ApiException(401,"Invalid email or password");
        return response(user);
    }
    private AuthResponse response(User user){
        return new AuthResponse(jwt.generate(user.getEmail(),user.getRole().name()),
                new UserDto(user.getId().toString(),user.getName(),user.getEmail(),user.getRole().name()));
    }
}
