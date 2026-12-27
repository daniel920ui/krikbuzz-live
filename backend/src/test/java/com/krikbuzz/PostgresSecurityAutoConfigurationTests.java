package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:krikbuzz-postgres-security;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "app.jwt.secret=PostgresProfileTestOnlySecretKeyLongEnoughForHS256",
        "app.jwt.expiration-ms=86400000",
        "app.simulator.enabled=false",
        "app.real-matches.live-refresh-ms=86400000"
})
@ActiveProfiles("postgres")
class PostgresSecurityAutoConfigurationTests {

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    @Test
    void postgresProfileDoesNotCreateSpringBootGeneratedInMemoryUser() {
        assertFalse(applicationContext.getBeansOfType(InMemoryUserDetailsManager.class).size() > 0,
                "PostgreSQL profile must exclude Boot's generated in-memory user service");
    }
}
