package com.zabisoft.research_paper_system_project.controller;

import com.zabisoft.research_paper_system_project.enums.OTPType;
import com.zabisoft.research_paper_system_project.exception.GlobalExceptionHandling;
import com.zabisoft.research_paper_system_project.helper.KeyHelper;
import com.zabisoft.research_paper_system_project.interfaces.EmailService;
import com.zabisoft.research_paper_system_project.repositories.UserRepository;
import com.zabisoft.research_paper_system_project.service.OTPService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;

import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(classes = OTPControllerIT.TestApplication.class)
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@Import(GlobalExceptionHandling.class)
class OTPControllerIT {            // <-- @Import(TestMocksConfig.class) HATA DIYA

    private static final String EMAIL = "student@example.com";

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.data.redis.ssl.enabled", () -> false);
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private StringRedisTemplate redisTemplate;
    @Autowired private UserRepository userRepository;
    @Autowired private EmailService emailService;

    @BeforeEach
    void setUp() {
        redisTemplate.delete(List.of(
                KeyHelper.otpKey(EMAIL, OTPType.FORGOT_PASSWORD),
                KeyHelper.resendKey(EMAIL, OTPType.FORGOT_PASSWORD),
                KeyHelper.resetAllowedKey(EMAIL)
        ));
        reset(userRepository, emailService);
    }

    @Test
    void forgotPasswordAndVerifyOtp_shouldWorkSuccessfully() throws Exception {

        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);

        mockMvc.perform(post("/api/v1/otp/forgot-password")
                        .contentType("application/json")
                        .content("""
                                { "email": "student@example.com" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCheck").value(true))
                .andExpect(jsonPath("$.message")
                        .value("If the account exists, an OTP will be sent"));

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendOtp(eq(EMAIL), otpCaptor.capture());
        String generatedOtp = otpCaptor.getValue();

        assertThat(generatedOtp).matches("\\d{6}");
        assertThat(redisTemplate.opsForValue()
                .get(KeyHelper.otpKey(EMAIL, OTPType.FORGOT_PASSWORD)))
                .isEqualTo(generatedOtp);

        mockMvc.perform(post("/api/v1/otp/verify-forgot-password")
                        .contentType("application/json")
                        .content("""
                                { "email": "student@example.com", "otp": "%s" }
                                """.formatted(generatedOtp)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCheck").value(true))
                .andExpect(jsonPath("$.message").value("OTP verified successfully"));

        assertThat(redisTemplate.hasKey(
                KeyHelper.otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).isFalse();
        assertThat(redisTemplate.opsForValue()
                .get(KeyHelper.resetAllowedKey(EMAIL))).isEqualTo("true");
    }
    @Test
    void forgotPassword_UserDoesNotExist_ShouldNotSendOtp() throws Exception {

        when(userRepository.existsByEmail(EMAIL)).thenReturn(false);

        // TODO 1: Send POST request to forgot-password endpoint.

        mockMvc.perform(post("/api/v1/otp/forgot-password")
                        .contentType("application/json")
                        .content("""
                         { "email": "student@example.com" }
                         """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseCheck").value(true))
                .andExpect(jsonPath("$.message").value("If the account exists, an OTP will be sent"));

        // TODO 2: Check HTTP status is OK.


        // TODO 3: Verify sendOtp() was never called.
        verify(emailService, never()).sendOtp(anyString(), anyString());


        // TODO 4: Verify OTP key does not exist in Redis.
        assertThat(redisTemplate.hasKey(KeyHelper.otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).isFalse();

        // TODO 5: Verify resetAllowedKey does not exist in Redis.
        assertThat(redisTemplate.hasKey(
                KeyHelper.resetAllowedKey(EMAIL)
        )).isFalse();


    }

    @Test
    void forgotPassword_UserExists_ShouldSendOtp() throws Exception {
        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        mockMvc.perform(post("/api/v1/otp/forgot-password")
                        .contentType("application/json")
                        .content("""
                             { "email": "student@example.com" }
                             """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message")
                        .value("If the account exists, an OTP will be sent"));

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService, times(1)).sendOtp(eq(EMAIL), otpCaptor.capture());

        String key = KeyHelper.otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
      //  assertThat(redisTemplate.hasKey(key)); // ----> Vaccous Assertion
        assertThat(redisTemplate.hasKey(key)).isTrue();// Bug 2 fix
        assertThat(redisTemplate.opsForValue().get(key))
                .isEqualTo(otpCaptor.getValue());                      // jo email gaya wahi Redis mein
        assertThat(redisTemplate.getExpire(key)).isBetween(1L, 300L);  // TTL laga
        assertThat(redisTemplate.hasKey(
                KeyHelper.resendKey(EMAIL, OTPType.FORGOT_PASSWORD))).isTrue(); // cooldown laga
    }

    @Test
    void verifyForgotPasswordOtp_InvalidOtp_ShouldFail() throws Exception {
        redisTemplate.opsForValue().set(KeyHelper.otpKey(EMAIL,OTPType.FORGOT_PASSWORD), "123456");
        mockMvc.perform(post("/api/v1/otp/verify-forgot-password")
                .contentType("application/json")
                .content("""
            {
                "email": "student@example.com",
                "otp": "000000"
            }
            """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.responseCheck").value(false))
                .andExpect(jsonPath("$.message").value("Invalid OTP"));;
        assertThat(redisTemplate.opsForValue()
                .get(KeyHelper.otpKey(EMAIL, OTPType.FORGOT_PASSWORD)))
                .isEqualTo("123456");
        assertThat(redisTemplate.opsForValue()
                .get(KeyHelper.otpKey(EMAIL, OTPType.FORGOT_PASSWORD) + ":attempts"))
                .isEqualTo("1");

    }


    @SpringBootConfiguration
    @EnableAutoConfiguration(excludeName = {
            "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
            "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration",
            "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration",
            "org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration"
    })
    @Import({ OTPController.class, OTPService.class, TestBeans.class })
    static class TestApplication { }

    @TestConfiguration
    static class TestBeans {

        @Bean
        EmailService emailService() {
            return mock(EmailService.class);
        }

        @Bean
        UserRepository userRepository() {
            return mock(UserRepository.class);
        }

        @Bean
        PasswordEncoder passwordEncoder() {
            return new BCryptPasswordEncoder();
        }

        // REAL RedisTemplate<String,Object> for OTPService
        // (Boot's default is RedisTemplate<Object,Object>, which does not match)
        @Bean
        RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory cf) {
            RedisTemplate<String, Object> template = new RedisTemplate<>();
            template.setConnectionFactory(cf);
            template.setKeySerializer(new StringRedisSerializer());
            template.setValueSerializer(
                    GenericJacksonJsonRedisSerializer.builder()
                            .enableUnsafeDefaultTyping()   // type info store hoti hai, taake Object wapas PendingRegistration bane
                            .build());
            return template;
        }
    }
}