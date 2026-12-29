package com.zabisoft.research_paper_system_project.controller;

import com.zabisoft.research_paper_system_project.ResearchPaperSystemProjectApplication;
import com.zabisoft.research_paper_system_project.config.SecurityConfig;
import com.zabisoft.research_paper_system_project.interfaces.AdminService;
import com.zabisoft.research_paper_system_project.service.JWTService;
import com.zabisoft.research_paper_system_project.service.MyUserDetailsService;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static com.zabisoft.research_paper_system_project.enums.PaperStatus.DRAFT;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminController.class)
@ContextConfiguration(classes = ResearchPaperSystemProjectApplication.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
public class AdminControllerTest {

    private static final String PENDING_URL = "/api/v1/admin/papers/pending";
    private static final String PAPER_URL = "/api/v1/admin/papers/{paperId}";
    private static final String PAPER_ID = "550e8400-e29b-41d4-a716-446655440000";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JWTService jwtService;

    @MockitoBean
    private AdminService adminService;

    @MockitoBean
    private MyUserDetailsService userDetailsService;

    @MockitoBean
    private CacheManager cacheManager;

    // ---------------------------------------------------------- 401: login nahi

    @Test
    void getPendingPapers_WithoutAuthentication_ShouldReturn401() throws Exception {
        mockMvc.perform(get(PENDING_URL))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(adminService);
    }

    @Test
    void getPaperById_WithoutAuthentication_ShouldReturn401() throws Exception {
        mockMvc.perform(get(PAPER_URL, PAPER_ID))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(adminService);
    }

    // ---------------------------------------------------------- 403: login hai, ijazat nahi
    // Test 3 baar chalta hai (har role ke liye). User "u" authenticated hai,
    // lekin ADMIN nahi, isliye 403 aur service tak request nahi pohanchti.

    @ParameterizedTest
    @ValueSource(strings = {"RESEARCHER", "READER", "REVIEWER"})
    void getPendingPapers_NonAdminRoles_ShouldReturn403(String role) throws Exception {
        mockMvc.perform(get(PENDING_URL).with(user("u").roles(role)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"RESEARCHER", "READER", "REVIEWER"})
    void getPaperById_NonAdminRoles_ShouldReturn403(String role) throws Exception {
        mockMvc.perform(get(PAPER_URL, PAPER_ID).with(user("u").roles(role)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminService);
    }

    // ---------------------------------------------------------- 200: admin

    @Test
    @WithMockUser(roles = "ADMIN")
    void getPendingPapers_AsAdmin_ShouldReturn200() throws Exception {
        mockMvc.perform(get(PENDING_URL))
                .andExpect(status().isOk());
        verify(adminService).getPapers(0, 5, null);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void getPendingPapers_WithValidParams_ShouldReturn200() throws Exception {
        mockMvc.perform(get(PENDING_URL)
                        .param("page", "2")
                        .param("size", "2")
                        .param("paperStatus", "DRAFT"))
                .andExpect(status().isOk());
        verify(adminService).getPapers(2, 2, DRAFT);
    }

    // ---------------------------------------------------------- 400: galat input

    @ParameterizedTest
    @ValueSource(strings = {"abc", "-1"})
    @WithMockUser(roles = "ADMIN")
    void getPendingPapers_WithInvalidPage_ShouldReturn400(String page) throws Exception {
        mockMvc.perform(get(PENDING_URL).param("page", page))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void getPendingPapers_WithInvalidSize_ShouldReturn400() throws Exception {
        mockMvc.perform(get(PENDING_URL).param("size", "abc"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminService);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void getPendingPapers_WithInvalidPaperStatus_ShouldReturn400() throws Exception {
        mockMvc.perform(get(PENDING_URL).param("paperStatus", "INVALID"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(adminService);
    }

    // ---------------------------------------------------------- 500: service error

    @Test
    @WithMockUser(roles = "ADMIN")
    void getPendingPapers_WhenServiceThrowsException_ShouldReturn500() throws Exception {
        when(adminService.getPapers(0, 5, null))
                .thenThrow(new RuntimeException("Something went wrong"));

        mockMvc.perform(get(PENDING_URL))
                .andExpect(status().isInternalServerError());
    }

    // ---------------------------------------------------------- JWT: filter + security milkar

    private UserDetails userWithRole(String username, String role) {
        return User.withUsername(username).password("x").roles(role).build();
    }

    private void stubToken(String token, String email, String role) {
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn(email);
        when(claims.get("role", String.class)).thenReturn(role);

        when(jwtService.extractAllClaims(token)).thenReturn(claims);
        when(userDetailsService.loadUserByUsername(email))
                .thenReturn(userWithRole(email, role));
    }

    @Test
    void validAdminToken_ShouldReturn200_andReachService() throws Exception {
        stubToken("good.jwt.token", "admin@x.com", "ADMIN");

        mockMvc.perform(get(PENDING_URL).header("Authorization", "Bearer good.jwt.token"))
                .andExpect(status().isOk());
        verify(adminService).getPapers(0, 5, null);
    }

    @Test
    void validResearcherToken_OnAdminEndpoint_ShouldReturn403() throws Exception {
        stubToken("r.jwt.token", "r@x.com", "RESEARCHER");

        mockMvc.perform(get(PENDING_URL).header("Authorization", "Bearer r.jwt.token"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(adminService);
    }

    @Test
    void rejectedToken_ShouldReturn401() throws Exception {
        when(jwtService.extractAllClaims("bad.jwt.token"))
                .thenThrow(new JwtException("Invalid signature"));

        mockMvc.perform(get(PENDING_URL).header("Authorization", "Bearer bad.jwt.token"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(adminService);
    }
}