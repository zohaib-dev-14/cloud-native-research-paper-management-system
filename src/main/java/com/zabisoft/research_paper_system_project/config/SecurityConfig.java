package com.zabisoft.research_paper_system_project.config;


import com.zabisoft.research_paper_system_project.filter.JWTFilter;
import com.zabisoft.research_paper_system_project.service.MyUserDetailsService;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;


@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {
//    private final MyUserDetailsService userDetailsService;
//    private final JWTFilter jwtFilter;
//    public SecurityConfig(MyUserDetailsService userDetailsService, JWTFilter jwtFilter) {
//        this.userDetailsService = userDetailsService;
//        this.jwtFilter = jwtFilter;
//    }
//
//    @Bean
//    public SecurityFilterChain securityFilterChain(HttpSecurity httpSecurity){
//        return httpSecurity.csrf(AbstractHttpConfigurer::disable)
//
//                .authorizeHttpRequests(
//                        auth -> auth
//
//                                .requestMatchers("/api/v1/auth/**")
//                                .permitAll()
//                                .requestMatchers("/api/v1/otp/**")
//                                .permitAll()
//                                .requestMatchers("/api/v1/admin/**")
//                                .hasRole("ADMIN")
//
//                                .requestMatchers("/api/v1/reviews/**")
//                                .hasAnyRole("REVIEWER", "ADMIN")
//
//
//                                .requestMatchers(
//                                        "/api/v1/papers/**",
//                                        "/api/v1/papers/my/**"
//                                )
//                                .hasAnyRole("RESEARCHER", "ADMIN")
//
//                                .requestMatchers(
//                                        "/api/v1/questions/**",
//                                        "/api/v1/show-papers/**"
//                                ).hasAnyRole("REVIEWER", "ADMIN", "READER", "RESEARCHER")
//                                .requestMatchers("/api/v1/files/**")
//                                .permitAll()
//                                .requestMatchers(
//                                        "/",
//                                        "/v3/api-docs/**",
//                                        "/swagger-ui/**",
//                                        "/swagger-ui.html",
//                                        "/logo.svg",
//                                        "/images/**",
//                                        "/css/**",
//                                        "/js/**",
//                                        "/actuator/health"
//                                ).hasRole("READER")
//                                .anyRequest().authenticated()
//                )
//                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
//                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
//                .build();
//    }
private final MyUserDetailsService userDetailsService;
    private final JWTFilter jwtFilter;

    public SecurityConfig(MyUserDetailsService userDetailsService, JWTFilter jwtFilter) {
        this.userDetailsService = userDetailsService;
        this.jwtFilter = jwtFilter;
    }

    // 1. Protects Swagger UI & root with a browser username/password popup
    @Bean
    @Order(1)
    public SecurityFilterChain swaggerSecurityFilterChain(
            HttpSecurity http,
            PasswordEncoder passwordEncoder
    ) throws Exception {

        String username = System.getenv("SWAGGER_USERNAME");
        String password = System.getenv("SWAGGER_PASSWORD");

        if (username == null || username.isBlank()
                || password == null || password.isBlank()) {
            throw new IllegalStateException(
                    "Swagger credentials are not configured!"
            );
        }

        UserDetails swaggerUser = User.withUsername(username)
                .password(passwordEncoder.encode(password))
                .roles("SWAGGER")
                .build();

        InMemoryUserDetailsManager userDetailsService =
                new InMemoryUserDetailsManager(swaggerUser);

        DaoAuthenticationProvider swaggerAuthProvider =
                new DaoAuthenticationProvider(userDetailsService);

        swaggerAuthProvider.setPasswordEncoder(passwordEncoder);

        return http
                .securityMatcher(
                        "/",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/v3/api-docs/**",
                        "/logo.svg",
                        "/images/**",
                        "/css/**",
                        "/js/**"
                )
                .authenticationManager(new ProviderManager(swaggerAuthProvider))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .anyRequest().hasRole("SWAGGER")
                )
                .httpBasic(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .build();
    }

    // 2. Protects all /api/** endpoints with stateless JWT
    @Bean
    @Order(2)
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll() // error forwards allowed
                        .requestMatchers("/api/v1/auth/**", "/api/v1/otp/**", "/api/v1/files/**",
                                "/actuator/health", "/error").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/reviews/**").hasAnyRole("REVIEWER", "ADMIN")
                        .requestMatchers("/api/v1/papers/**", "/api/v1/papers/my/**").hasAnyRole("RESEARCHER", "ADMIN")
                        .requestMatchers("/api/v1/questions/**", "/api/v1/show-papers/**").hasAnyRole("REVIEWER", "ADMIN", "READER", "RESEARCHER")
                        .anyRequest().authenticated()
                )
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(e -> e.authenticationEntryPoint(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))) // converts 403 error into 401
                .build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider daoAuthenticationProvider = new DaoAuthenticationProvider(
                userDetailsService
        );
        daoAuthenticationProvider.setPasswordEncoder(passwordEncoder());
        return daoAuthenticationProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) {
        return configuration.getAuthenticationManager();
    }
}
