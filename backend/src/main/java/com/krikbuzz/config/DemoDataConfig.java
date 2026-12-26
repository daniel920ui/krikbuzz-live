package com.krikbuzz.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.krikbuzz.entity.Role;
import com.krikbuzz.entity.User;
import com.krikbuzz.repository.UserRepository;

@Component
public class DemoDataConfig implements ApplicationRunner {
    private final UserRepository users;
    private final PasswordEncoder passwords;
    @Value("${DEMO_ADMIN_EMAIL:}") private String adminEmail;
    @Value("${DEMO_ADMIN_PASSWORD:}") private String adminPassword;
    public DemoDataConfig(UserRepository users,PasswordEncoder passwords){this.users=users;this.passwords=passwords;}
    @Override public void run(ApplicationArguments args){
        if(adminEmail==null || adminEmail.isBlank() || adminPassword==null || adminPassword.isBlank()) return;
        if(users.findByEmailIgnoreCase(adminEmail).isEmpty()){
            var u=new User();u.setName("Krikbuzz Admin");u.setEmail(adminEmail);
            u.setPasswordHash(passwords.encode(adminPassword));u.setRole(Role.ADMIN);users.save(u);
        }
    }
}
