package com.zabisoft.research_paper_system_project.filter;

import com.zabisoft.research_paper_system_project.service.JWTService;
import com.zabisoft.research_paper_system_project.service.MyUserDetailsService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.MalformedJwtException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtFilterTest {

    private static final String USERNAME = "student@example.com";

    @Mock
    JWTService jwtService;
    @Mock
    MyUserDetailsService userDetailsService;
    @InjectMocks
    JWTFilter jwtFilter;

    MockHttpServletRequest request = new MockHttpServletRequest();
    MockHttpServletResponse response = new MockHttpServletResponse();
    MockFilterChain chain = new MockFilterChain();

    @AfterEach
    void clearContext() {
        // SecurityContextHolder static hai, saaf na karein to tests ek doosre ko kharab karte hain
        SecurityContextHolder.clearContext();
    }

    private UserDetails researcher() {
        return User.withUsername(USERNAME).password("x").roles("RESEARCHER").build();
    }

    private Claims claimsFor(String email, String role) {
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn(email);
        when(claims.get("role", String.class)).thenReturn(role);
        return claims;
    }

    @Test
    void noAuthorizationHeader_continuesChain_withoutAuthentication() throws Exception {
        jwtFilter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(jwtService, userDetailsService);
    }

    @Test
    void headerWithoutBearerPrefix_isIgnored() throws Exception {
        request.addHeader("Authorization", "Basic abc123");

        jwtFilter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(jwtService, userDetailsService);
    }



    @Test
    void validToken_setsAuthentication() throws Exception {
        Claims claims = claimsFor(USERNAME, "RESEARCHER");
        request.addHeader("Authorization", "Bearer valid.jwt.token");
        when(jwtService.extractAllClaims("valid.jwt.token")).thenReturn(claims);
        when(userDetailsService.loadUserByUsername(USERNAME)).thenReturn(researcher());

        jwtFilter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth).isNotNull();
        assertThat(auth.getName()).isEqualTo(USERNAME);
        assertThat(auth.getAuthorities()).extracting(Object::toString)
                .contains("ROLE_RESEARCHER");
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    void invalidToken_doesNotAuthenticate_butChainContinues() throws Exception {
        request.addHeader("Authorization", "Bearer bad.jwt.token");
        when(jwtService.extractAllClaims("bad.jwt.token"))
                .thenThrow(new JwtException("Invalid signature"));

        jwtFilter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(userDetailsService);
    }

    @Test
    void malformedToken_doesNotAuthenticate() throws Exception {
        request.addHeader("Authorization", "Bearer garbage"); // no dots, never parsed

        jwtFilter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(jwtService, userDetailsService);
    }
}