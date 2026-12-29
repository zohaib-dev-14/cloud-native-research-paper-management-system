package com.zabisoft.research_paper_system_project.filter;

import com.zabisoft.research_paper_system_project.service.JWTService;
import com.zabisoft.research_paper_system_project.service.MyUserDetailsService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JWTFilter extends OncePerRequestFilter {
    private final JWTService jwtService;
    private final MyUserDetailsService userDetailsService;

    public JWTFilter(JWTService jwtService, MyUserDetailsService userDetailsService) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
    }

//    @Override
//    protected void doFilterInternal(
//            @NonNull HttpServletRequest request,
//            @NonNull HttpServletResponse response,
//            @NonNull FilterChain filterChain
//    ) throws ServletException, IOException {
//
//
//        // handled exception for malformed or modified token
//        try {
//            String authHeader = request.getHeader("Authorization");
//            String email = null;
//            String token = null;
//
//            if (authHeader != null && authHeader.startsWith("Bearer ")) {
//                token = authHeader.substring(7);
//                if (token.contains(".")) {
//                    email = jwtService.extractUserName(token);
//                } else {
//                    // Refresh token hai — JWT parse mat karo
//                    filterChain.doFilter(request, response);
//                    return;
//                }
//            }
//
//
//            if (email != null && SecurityContextHolder.getContext().getAuthentication() == null) {
//
//                UserDetails userDetails = userDetailsService.loadUserByUsername(email);
//
//                if (jwtService.validateToken(token, userDetails.getUsername())) {
//                    String role = jwtService.extractRole(token);
//                    UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
//                            userDetails,
//                            null,
//                            List.of(
//                                    new SimpleGrantedAuthority("ROLE_" + role)
//                            )
//                    );
//                    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
//                    SecurityContextHolder.getContext().setAuthentication(authToken);
//                }
//
//
//            }
//        } catch (JwtException | IllegalArgumentException | UsernameNotFoundException ex) {
//            SecurityContextHolder.clearContext();
//        }
//        filterChain.doFilter(request, response);
//
//    }
@Override
protected void doFilterInternal(
        @NonNull HttpServletRequest request,
        @NonNull HttpServletResponse response,
        @NonNull FilterChain filterChain
) throws ServletException, IOException {

    try {
        String authHeader = request.getHeader("Authorization");

        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);

            // Only parse standard 3-part JWS tokens within a safe size limit
            if (token.length() <= 2048 && token.chars().filter(c -> c == '.').count() == 2) {
                Claims claims = jwtService.extractAllClaims(token); // Parsed & verified ONCE
                String email = claims.getSubject();

                if (email != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                    UserDetails userDetails = userDetailsService.loadUserByUsername(email);

                    if (email.equals(userDetails.getUsername())) {
                        String role = claims.get("role", String.class);
                        UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                                userDetails,
                                null,
                                List.of(new SimpleGrantedAuthority("ROLE_" + role))
                        );
                        authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(authToken);
                    }
                }
            }
        }
    } catch (JwtException | IllegalArgumentException | UsernameNotFoundException ex) {
        SecurityContextHolder.clearContext();
    }

    filterChain.doFilter(request, response);
}


    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
        String path = request.getRequestURI();
        return path.startsWith("/swagger-ui")
                || path.startsWith("/v3/api-docs")
                || path.equals("/")
                || path.equals("/swagger-ui.html");
    }
}
