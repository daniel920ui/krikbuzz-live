package com.krikbuzz.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class AuthDtos {
    public record SignupRequest(@NotBlank @Size(min=2,max=100) String name,@Email @NotBlank String email,@Size(min=8,max=72) String password) {}
    public record LoginRequest(@Email @NotBlank String email,@NotBlank String password) {}
    public record UserDto(String id,String name,String email,String role) {}
    public record AuthResponse(String token,UserDto user) {}
}
