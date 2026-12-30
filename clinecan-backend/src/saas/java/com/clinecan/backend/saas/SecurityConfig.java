package com.clinecan.backend.saas;

import jakarta.persistence.EntityManager;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.password.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.http.HttpStatus;
import static org.springframework.http.HttpMethod.*;

@Configuration
@Profile("saas")
class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    UserDetailsService accounts(EntityManager db) {
        return input -> {
            Account account = db.createQuery("from Account where passwordHash <> '!' and email = :email", Account.class)
                    .setParameter("email", Workspace.normalize(input)).getResultList().stream().findFirst()
                    .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
            return new SessionVersion.Principal(account);
        };
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http, org.springframework.jdbc.core.JdbcTemplate jdbc) throws Exception {
        return http
            .csrf(csrf -> csrf.ignoringRequestMatchers("/api/saas/payments/webhook", "/api/saas/payments/callback"))
            .addFilterBefore(new SessionVersion(jdbc), UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(new LoginLimit(), UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                .requestMatchers(GET, "/api/saas/csrf").permitAll()
                .requestMatchers(POST, "/api/saas/register").anonymous()
                .requestMatchers(POST, "/api/saas/payments/webhook", "/api/saas/payments/callback").permitAll()
                .requestMatchers(POST, "/api/saas/forgot", "/api/saas/reset", "/api/saas/verify").permitAll()
                .requestMatchers("/api/saas/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/saas/**").hasAnyRole("USER", "ADMIN")
                .anyRequest().denyAll())
            .requestCache(cache -> cache.disable())
            .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .formLogin(form -> form.loginPage("/api/saas/login").loginProcessingUrl("/api/saas/login")
                .usernameParameter("email")
                .successHandler((req, res, auth) -> res.setStatus(204))
                .failureHandler((req, res, error) -> res.setStatus(401)))
            .logout(out -> out.logoutUrl("/api/saas/logout")
                .invalidateHttpSession(true).deleteCookies("CLINECAN_SESSION")
                .logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
            .build();
    }
}
