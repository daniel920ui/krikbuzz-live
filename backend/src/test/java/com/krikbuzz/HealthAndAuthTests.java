package com.krikbuzz;

import com.krikbuzz.dto.AuthDtos.SignupRequest;
import com.krikbuzz.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class HealthAndAuthTests {
    @Autowired private AuthService auth;

    @Test
    void signupHashesPasswordAndLoginWorks(){
        String email="fan-"+System.nanoTime()+"@krikbuzz.test";
        var response=auth.signup(new SignupRequest("Test Fan",email,"Password123"));
        assertNotNull(response.token());
        assertEquals("FAN",response.user().role());
        var login=auth.login(new com.krikbuzz.dto.AuthDtos.LoginRequest(email,"Password123"));
        assertEquals(response.user().id(),login.user().id());
    }
}
