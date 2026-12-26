package com.krikbuzz.config;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.krikbuzz.security.JwtFilter;

@Configuration
@EnableMethodSecurity
@SuppressWarnings("unused")
public class SecurityConfig {
    @Value("${app.frontend-url:http://localhost:3000}") private String frontendUrl;
    @Bean PasswordEncoder passwordEncoder(){return new BCryptPasswordEncoder();}
    @Bean CorsConfigurationSource corsConfigurationSource(){
        var c=new CorsConfiguration();
        c.setAllowedOrigins(List.of(frontendUrl,"http://localhost:3000"));
        c.setAllowedMethods(List.of("GET","POST","PUT","DELETE","OPTIONS"));
        c.setAllowedHeaders(List.of("*"));
        c.setAllowCredentials(true);
        var source=new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**",c);
        return source;
    }
    @Bean SecurityFilterChain security(HttpSecurity http,JwtFilter jwt) throws Exception {
        http.csrf(csrf->csrf.disable()).cors(Customizer.withDefaults())
            .sessionManagement(sm->sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(exceptions->exceptions
                .authenticationEntryPoint((request,response,exception)->{
                    response.setStatus(401);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"Authentication required\"}");
                })
                .accessDeniedHandler((request,response,exception)->{
                    response.setStatus(403);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"Forbidden\"}");
                }))
            .authorizeHttpRequests(auth->auth
                .requestMatchers("/api/health","/api/auth/**","/ws/**","/topic/**").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET,"/api/matches","/api/matches/*","/api/matches/*/balls","/api/matches/*/scorecard","/api/matches/*/leaderboard","/api/matches/*/chat","/api/cricket/matches","/api/cricket/matches/*").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST,"/api/matches/*/ask","/api/cricket/matches/*/insight").permitAll()
                .requestMatchers("/api/diagnostics/gemini").hasRole("ADMIN")
                .requestMatchers("/api/profile","/api/matches/*/predictions","/api/matches/*/chat","/api/matches/*/simulate","/api/matches/*/simulate/**").authenticated()
                .anyRequest().authenticated())
            .addFilterBefore(jwt,UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
