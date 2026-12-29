package com.zabisoft.research_paper_system_project.service;

import com.zabisoft.research_paper_system_project.dto.*;
import com.zabisoft.research_paper_system_project.enums.OTPType;
import com.zabisoft.research_paper_system_project.enums.Role;
import com.zabisoft.research_paper_system_project.interfaces.EmailService;
import com.zabisoft.research_paper_system_project.repositories.UserRepository;
import com.zabisoft.research_paper_system_project.response.GenericApiResponse;

import jakarta.validation.constraints.Email;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import static com.zabisoft.research_paper_system_project.helper.KeyHelper.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OTPServiceTest {

    private static final String EMAIL = "test@example.com";
    // Same address as EMAIL, but dirty: mixed case, spaces and CR/LF. Must normalize to EMAIL.
    private static final String RAW_EMAIL = "  Test@Example.COM\r\n";
    private static final Duration FIVE_MIN = Duration.ofMinutes(5);
    private static final Duration TEN_MIN = Duration.ofMinutes(10);
    private static final Duration THIRTY_SEC = Duration.ofSeconds(30);

    @Mock private EmailService emailService;
    @Mock private RedisTemplate<String, Object> redisTemplate;
    @Mock private StringRedisTemplate stringRedisTemplate;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private UserRepository userRepository;
    @Mock private ValueOperations<String, Object> objectValueOps;
    @Mock private ValueOperations<String, String> stringValueOps;

    private OTPService otpService;

    @BeforeEach
    void setUp() {
        // Built manually on purpose: with @InjectMocks, RedisTemplate and StringRedisTemplate
        // mocks are both assignable to a "RedisTemplate" constructor parameter, so Mockito
        // may inject the wrong one (flaky tests). Argument order = field order in OTPService.
        otpService = new OTPService(
                emailService,
                redisTemplate,
                stringRedisTemplate,
                passwordEncoder,
                userRepository
        );

        lenient().when(redisTemplate.opsForValue()).thenReturn(objectValueOps);
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(stringValueOps);
    }

    // helpers ---------------------------------------------------------------

    private static SendOTPRequest sendOtpRequest(OTPType type) {
        return sendOtpRequest(EMAIL, type);
    }

    private static SendOTPRequest sendOtpRequest(String email, OTPType type) {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(email);
        req.setOtpType(type);
        return req;
    }

    private static VerifyOTPRequest verifyRequest(OTPType type, String otp) {
        return verifyRequest(EMAIL, type, otp);
    }

    private static VerifyOTPRequest verifyRequest(String email, OTPType type, String otp) {
        VerifyOTPRequest req = new VerifyOTPRequest();
        req.setEmail(email);
        req.setOtpType(type);
        req.setOtp(otp);
        return req;
    }

    private static RegisterRequest registerRequest() {
        RegisterRequest req = new RegisterRequest();
        req.setName("Test User");
        req.setEmail(EMAIL);
        req.setPassword("pass123");
        req.setRole(Role.READER);
        return req;
    }

    private static SendForgetPasswordOTP forgotRequest(String email) {
        SendForgetPasswordOTP req = new SendForgetPasswordOTP();
        req.setEmail(email);
        return req;
    }

    /** Stubs the 30s cooldown key: acquired=true -> first request wins, false -> cooldown active. */
    private void stubCooldown(OTPType type, boolean acquired) {
        when(stringValueOps.setIfAbsent(
                eq(resendKey(EMAIL, type)), eq("1"), eq(THIRTY_SEC)))
                .thenReturn(acquired);
    }

    private void verifyNothingTouched() {
        verifyNoInteractions(userRepository);
        verifyNoInteractions(passwordEncoder);
        verifyNoInteractions(redisTemplate);
        verifyNoInteractions(stringRedisTemplate);
        verifyNoInteractions(emailService);
    }

    // -----------------------------------------
    // sendRegistrationOTP
    // -----------------------------------------

    @Test
    void sendRegistrationOTP_Success_StoresEncodedPendingUserAndEmailsStoredOtp() {
        RegisterRequest req = registerRequest();

        when(userRepository.existsByEmail(EMAIL)).thenReturn(false);
        when(passwordEncoder.encode("pass123")).thenReturn("encodedPass");
        when(objectValueOps.setIfAbsent(
                eq(registrationKey(EMAIL)), any(PendingRegistration.class), eq(FIVE_MIN)))
                .thenReturn(true);

        stubCooldown(OTPType.REGISTER, true);
        String otpKey = otpKey(EMAIL, OTPType.REGISTER);
        when(stringValueOps.get(otpKey)).thenReturn(null);
        when(stringValueOps.setIfAbsent(eq(otpKey), anyString(), eq(FIVE_MIN))).thenReturn(true);

        GenericApiResponse response = otpService.sendRegistrationOTP(req);

        assertTrue(response.isResponseCheck());

        // pending registration has the ENCODED password, never the raw one
        ArgumentCaptor<PendingRegistration> pendingCaptor =
                ArgumentCaptor.forClass(PendingRegistration.class);
        verify(objectValueOps).setIfAbsent(
                eq(registrationKey(EMAIL)), pendingCaptor.capture(), eq(FIVE_MIN));
        PendingRegistration pending = pendingCaptor.getValue();
        assertEquals("Test User", pending.getName());
        assertEquals(EMAIL, pending.getEmail());
        assertEquals("encodedPass", pending.getPassword());
        assertNotEquals("pass123", pending.getPassword());
        assertEquals(Role.READER, pending.getRole());

        // the OTP that was stored in Redis is the same OTP that was e-mailed
        ArgumentCaptor<String> storedOtp = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> sentOtp = ArgumentCaptor.forClass(String.class);
        verify(stringValueOps).setIfAbsent(eq(otpKey), storedOtp.capture(), eq(FIVE_MIN));
        verify(emailService).sendOtp(eq(EMAIL), sentOtp.capture());
        assertNotNull(sentOtp.getValue());
        assertFalse(sentOtp.getValue().isBlank());
        assertEquals(storedOtp.getValue(), sentOtp.getValue());

        // nothing is rolled back on success
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void sendRegistrationOTP_EmailAlreadyRegistered_ThrowsAndTouchesNothing() {
        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.sendRegistrationOTP(registerRequest()));

        assertEquals("Email already registered", ex.getMessage());
        // fail fast: no password hashing, no Redis writes, no e-mail
        verifyNoInteractions(passwordEncoder);
        verifyNoInteractions(redisTemplate);
        verifyNoInteractions(stringRedisTemplate);
        verifyNoInteractions(emailService);
    }

    @Test
    void sendRegistrationOTP_NormalizesEmailAndName_BeforeUsingThemEverywhere() {
        RegisterRequest req = registerRequest();
        req.setEmail(RAW_EMAIL);
        req.setName("  Test\r\nUser  ");

        // stubs use the NORMALIZED e-mail (trimmed, lower-case, no CR/LF), so they double as assertions
        when(userRepository.existsByEmail(EMAIL)).thenReturn(false);
        when(passwordEncoder.encode("pass123")).thenReturn("encodedPass");
        when(objectValueOps.setIfAbsent(
                eq(registrationKey(EMAIL)), any(PendingRegistration.class), eq(FIVE_MIN)))
                .thenReturn(true);
        stubCooldown(OTPType.REGISTER, true);
        String otpKey = otpKey(EMAIL, OTPType.REGISTER);
        when(stringValueOps.get(otpKey)).thenReturn(null);
        when(stringValueOps.setIfAbsent(eq(otpKey), anyString(), eq(FIVE_MIN))).thenReturn(true);

        otpService.sendRegistrationOTP(req);

        ArgumentCaptor<PendingRegistration> pendingCaptor =
                ArgumentCaptor.forClass(PendingRegistration.class);
        verify(objectValueOps).setIfAbsent(
                eq(registrationKey(EMAIL)), pendingCaptor.capture(), eq(FIVE_MIN));
        assertEquals(EMAIL, pendingCaptor.getValue().getEmail());
        assertEquals("TestUser", pendingCaptor.getValue().getName());
        verify(emailService).sendOtp(eq(EMAIL), anyString());
    }

    @Test
    void sendRegistrationOTP_CrlfInsideEmail_NeverReachesRedisKeysOrMailRecipient() {
        RegisterRequest req = registerRequest();
        req.setEmail("victim@example.com\r\nBcc: evil@example.com");

        when(passwordEncoder.encode("pass123")).thenReturn("encodedPass");
        when(objectValueOps.setIfAbsent(anyString(), any(PendingRegistration.class), any(Duration.class)))
                .thenReturn(true);
        when(stringValueOps.setIfAbsent(anyString(), eq("1"), eq(THIRTY_SEC))).thenReturn(true);
        when(stringValueOps.get(anyString())).thenReturn(null);
        when(stringValueOps.setIfAbsent(anyString(), anyString(), eq(FIVE_MIN))).thenReturn(true);

        otpService.sendRegistrationOTP(req);

        ArgumentCaptor<String> mailTo = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendOtp(mailTo.capture(), anyString());
        assertFalse(mailTo.getValue().contains("\r"));
        assertFalse(mailTo.getValue().contains("\n"));

        ArgumentCaptor<String> pendingKey = ArgumentCaptor.forClass(String.class);
        verify(objectValueOps).setIfAbsent(
                pendingKey.capture(), any(PendingRegistration.class), any(Duration.class));
        assertFalse(pendingKey.getValue().contains("\r"));
        assertFalse(pendingKey.getValue().contains("\n"));
    }

    @Test
    void sendRegistrationOTP_NullEmail_ThrowsClearErrorAndTouchesNothing() {
        RegisterRequest req = registerRequest();
        req.setEmail(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.sendRegistrationOTP(req));

        assertEquals("Email is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void sendRegistrationOTP_BlankEmail_ThrowsClearError() {
        RegisterRequest req = registerRequest();
        req.setEmail(" \r\n ");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.sendRegistrationOTP(req));

        assertEquals("Email is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void sendRegistrationOTP_NullName_ThrowsClearErrorAndTouchesNothing() {
        RegisterRequest req = registerRequest();
        req.setName(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.sendRegistrationOTP(req));

        assertEquals("Name is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void sendRegistrationOTP_BlankName_ThrowsClearError() {
        RegisterRequest req = registerRequest();
        req.setName("  \r\n ");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.sendRegistrationOTP(req));

        assertEquals("Name is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void sendRegistrationOTP_AlreadyPending_ThrowsAndSendsNothing() {
        RegisterRequest req = registerRequest();

        when(passwordEncoder.encode("pass123")).thenReturn("encodedPass");
        when(objectValueOps.setIfAbsent(
                eq(registrationKey(EMAIL)), any(PendingRegistration.class), eq(FIVE_MIN)))
                .thenReturn(false);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.sendRegistrationOTP(req));

        assertEquals("Registration already pending...", ex.getMessage());
        verifyNoInteractions(emailService);
        verifyNoInteractions(stringRedisTemplate);
        // the pending entry belongs to someone else's request: must NOT be deleted
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void sendRegistrationOTP_RedisReturnsNull_TreatedAsAlreadyPending() {
        RegisterRequest req = registerRequest();

        when(passwordEncoder.encode("pass123")).thenReturn("encodedPass");
        when(objectValueOps.setIfAbsent(anyString(), any(PendingRegistration.class), any(Duration.class)))
                .thenReturn(null);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.sendRegistrationOTP(req));

        assertEquals("Registration already pending...", ex.getMessage());
        verifyNoInteractions(emailService);
    }

    @Test
    void sendRegistrationOTP_EmailFails_ExceptionPropagatesAndEverythingIsRolledBack() {
        RegisterRequest req = registerRequest();

        when(passwordEncoder.encode("pass123")).thenReturn("encodedPass");
        when(objectValueOps.setIfAbsent(anyString(), any(PendingRegistration.class), any(Duration.class)))
                .thenReturn(true);

        stubCooldown(OTPType.REGISTER, true);
        String otpKey = otpKey(EMAIL, OTPType.REGISTER);
        when(stringValueOps.get(otpKey)).thenReturn(null);
        when(stringValueOps.setIfAbsent(eq(otpKey), anyString(), eq(FIVE_MIN))).thenReturn(true);
        doThrow(new RuntimeException("SMTP down"))
                .when(emailService).sendOtp(anyString(), anyString());

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.sendRegistrationOTP(req));

        assertEquals("SMTP down", ex.getMessage());
        // user must be able to retry immediately: pending entry, OTP and cooldown are removed
        verify(redisTemplate).delete(registrationKey(EMAIL));
        verify(stringRedisTemplate).delete(otpKey);
        verify(stringRedisTemplate).delete(resendKey(EMAIL, OTPType.REGISTER));
    }

    @Test
    void sendRegistrationOTP_CooldownActive_ThrowsAndRollsBackPendingEntry() {
        RegisterRequest req = registerRequest();

        when(passwordEncoder.encode("pass123")).thenReturn("encodedPass");
        when(objectValueOps.setIfAbsent(anyString(), any(PendingRegistration.class), any(Duration.class)))
                .thenReturn(true);
        stubCooldown(OTPType.REGISTER, false);

        assertThrows(OTPService.OtpCooldownException.class,
                () -> otpService.sendRegistrationOTP(req));

        verify(redisTemplate).delete(registrationKey(EMAIL));
        verifyNoInteractions(emailService);
    }

    // -----------------------------------------
    // resendRegistrationOTP
    // -----------------------------------------

    @Test
    void resendRegistrationOTP_Success_ReusesExistingOtp() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(EMAIL);

        when(redisTemplate.hasKey(registrationKey(EMAIL))).thenReturn(true);
        stubCooldown(OTPType.REGISTER, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.REGISTER))).thenReturn("123456");

        GenericApiResponse response = otpService.resendRegistrationOTP(req);

        assertTrue(response.isResponseCheck());
        assertEquals(OTPType.REGISTER, req.getOtpType());
        verify(emailService).sendOtp(EMAIL, "123456");
        verify(stringValueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void resendRegistrationOTP_MixedCaseEmail_FindsPendingRegistrationAndMailsNormalizedAddress() {
        // Regression: registration stored the pending entry under the lower-cased e-mail, but
        // resend used the raw one -> "Registration expired".
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(RAW_EMAIL);

        when(redisTemplate.hasKey(registrationKey(EMAIL))).thenReturn(true);
        stubCooldown(OTPType.REGISTER, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.REGISTER))).thenReturn("123456");

        GenericApiResponse response = otpService.resendRegistrationOTP(req);

        assertTrue(response.isResponseCheck());
        verify(emailService).sendOtp(EMAIL, "123456");
    }

    @Test
    void resendRegistrationOTP_NullEmail_ThrowsClearErrorAndTouchesNothing() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.resendRegistrationOTP(req));

        assertEquals("Email is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void resendRegistrationOTP_RegistrationExpired_Throws() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(EMAIL);

        when(redisTemplate.hasKey(registrationKey(EMAIL))).thenReturn(false);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.resendRegistrationOTP(req));

        assertEquals("Registration expired", ex.getMessage());
        verifyNoInteractions(emailService);
        verifyNoInteractions(stringRedisTemplate);
    }

    @Test
    void resendRegistrationOTP_HasKeyReturnsNull_TreatedAsExpired() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(EMAIL);

        when(redisTemplate.hasKey(anyString())).thenReturn(null);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.resendRegistrationOTP(req));

        assertEquals("Registration expired", ex.getMessage());
        verifyNoInteractions(emailService);
    }

    @Test
    void resendRegistrationOTP_CooldownActive_ThrowsCooldownException() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(EMAIL);

        when(redisTemplate.hasKey(anyString())).thenReturn(true);
        stubCooldown(OTPType.REGISTER, false);

        OTPService.OtpCooldownException ex = assertThrows(OTPService.OtpCooldownException.class,
                () -> otpService.resendRegistrationOTP(req));

        assertEquals("Wait 30 seconds before trying again", ex.getMessage());
        verifyNoInteractions(emailService);
    }

    // -----------------------------------------
    // forgotPasswordOTP
    // -----------------------------------------

    @Test
    void forgotPasswordOTP_ExistingOtp_IsResentNotRegenerated() {
        SendForgetPasswordOTP req = forgotRequest(EMAIL);

        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        stubCooldown(OTPType.FORGOT_PASSWORD, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).thenReturn("654321");

        GenericApiResponse response = otpService.forgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());
        verify(emailService).sendOtp(EMAIL, "654321");
        verify(stringValueOps, never()).setIfAbsent(
                eq(otpKey(EMAIL, OTPType.FORGOT_PASSWORD)), anyString(), any(Duration.class));
    }

    @Test
    void forgotPasswordOTP_NoExistingOtp_GeneratesStoresAndSends() {
        SendForgetPasswordOTP req = forgotRequest(EMAIL);

        String key = otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        stubCooldown(OTPType.FORGOT_PASSWORD, true);
        when(stringValueOps.get(key)).thenReturn(null);
        when(stringValueOps.setIfAbsent(eq(key), anyString(), eq(FIVE_MIN))).thenReturn(true);

        otpService.forgotPasswordOTP(req);

        ArgumentCaptor<String> storedOtp = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> sentOtp = ArgumentCaptor.forClass(String.class);
        verify(stringValueOps).setIfAbsent(eq(key), storedOtp.capture(), eq(FIVE_MIN));
        verify(emailService).sendOtp(eq(EMAIL), sentOtp.capture());
        assertEquals(storedOtp.getValue(), sentOtp.getValue());
    }

    @Test
    void forgotPasswordOTP_MixedCaseEmail_LooksUpUserAndKeysByNormalizedEmail() {
        SendForgetPasswordOTP req = forgotRequest(RAW_EMAIL);

        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        stubCooldown(OTPType.FORGOT_PASSWORD, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).thenReturn("654321");

        GenericApiResponse response = otpService.forgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());
        verify(emailService).sendOtp(EMAIL, "654321");
    }

    @Test
    void forgotPasswordOTP_NullEmail_ThrowsClearErrorAndTouchesNothing() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.forgotPasswordOTP(forgotRequest(null)));

        assertEquals("Email is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void forgotPasswordOTP_UserNotFound_ReturnsGenericResponseAndDoesNothing() {
        SendForgetPasswordOTP req = forgotRequest("missing@example.com");

        when(userRepository.existsByEmail("missing@example.com")).thenReturn(false);

        GenericApiResponse response = otpService.forgotPasswordOTP(req);

        // same "success" shape as an existing account: no user enumeration
        assertTrue(response.isResponseCheck());
        verifyNoInteractions(emailService);
        verifyNoInteractions(stringRedisTemplate);
    }

    @Test
    void forgotPasswordOTP_CooldownActive_ReturnsGenericResponseWithoutLeaking() {
        SendForgetPasswordOTP req = forgotRequest(EMAIL);

        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        stubCooldown(OTPType.FORGOT_PASSWORD, false);

        GenericApiResponse response = otpService.forgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());
        verifyNoInteractions(emailService);
        // must not delete a cooldown that belongs to another request
        verify(stringRedisTemplate, never()).delete(anyString());
    }

    @Test
    void forgotPasswordOTP_EmailFails_ExceptionPropagatesAndCooldownIsReleased() {
        SendForgetPasswordOTP req = forgotRequest(EMAIL);

        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        stubCooldown(OTPType.FORGOT_PASSWORD, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).thenReturn("654321");
        doThrow(new RuntimeException("SMTP down"))
                .when(emailService).sendOtp(anyString(), anyString());

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.forgotPasswordOTP(req));

        // a real server failure is NOT swallowed (only the cooldown case is)
        assertEquals("SMTP down", ex.getMessage());
        verify(stringRedisTemplate).delete(resendKey(EMAIL, OTPType.FORGOT_PASSWORD));
    }

    // -----------------------------------------
    // resendForgotPasswordOTP
    // -----------------------------------------

    @Test
    void resendForgotPasswordOTP_UserNotFound_ReturnsGenericResponseAndDoesNothing() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail("missing@example.com");

        when(userRepository.existsByEmail("missing@example.com")).thenReturn(false);

        GenericApiResponse response = otpService.resendForgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());
        verifyNoInteractions(emailService);
        verifyNoInteractions(stringRedisTemplate);
    }

    @Test
    void resendForgotPasswordOTP_UserExists_SendsExistingOtp() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(EMAIL);

        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        stubCooldown(OTPType.FORGOT_PASSWORD, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).thenReturn("111111");

        GenericApiResponse response = otpService.resendForgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());
        assertEquals(OTPType.FORGOT_PASSWORD, req.getOtpType());
        verify(emailService).sendOtp(EMAIL, "111111");
    }

    @Test
    void resendForgotPasswordOTP_MixedCaseEmail_LooksUpUserAndKeysByNormalizedEmail() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(RAW_EMAIL);

        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        stubCooldown(OTPType.FORGOT_PASSWORD, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).thenReturn("111111");

        GenericApiResponse response = otpService.resendForgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());
        verify(emailService).sendOtp(EMAIL, "111111");
    }

    @Test
    void resendForgotPasswordOTP_NullEmail_ThrowsClearErrorAndTouchesNothing() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.resendForgotPasswordOTP(req));

        assertEquals("Email is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void resendForgotPasswordOTP_UserExists_GeneratesNewOtpWhenMissing() {
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(EMAIL);

        String otpKey = otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        stubCooldown(OTPType.FORGOT_PASSWORD, true);
        when(stringValueOps.get(otpKey)).thenReturn(null);

        GenericApiResponse response = otpService.resendForgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());

        ArgumentCaptor<String> storedOtp = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> sentOtp = ArgumentCaptor.forClass(String.class);
        verify(stringValueOps).set(eq(otpKey), storedOtp.capture(), eq(FIVE_MIN));
        verify(emailService).sendOtp(eq(EMAIL), sentOtp.capture());
        assertEquals(storedOtp.getValue(), sentOtp.getValue());
    }

    @Test
    void resendForgotPasswordOTP_UserExists_CooldownActive_ReturnsGenericResponse() {
        // Same response as "user not found", so the cooldown can't be used to detect accounts.
        SendOTPRequest req = new SendOTPRequest();
        req.setEmail(EMAIL);

        when(userRepository.existsByEmail(EMAIL)).thenReturn(true);
        stubCooldown(OTPType.FORGOT_PASSWORD, false);

        GenericApiResponse response = otpService.resendForgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());
        verifyNoInteractions(emailService);
    }

    // -----------------------------------------
    // sendOTP / processAndSendOtp
    // -----------------------------------------

    @Test
    void sendOTP_ExistingOtp_ReusedWithoutGeneratingNew() {
        stubCooldown(OTPType.REGISTER, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.REGISTER))).thenReturn("222222");

        otpService.sendOTP(sendOtpRequest(OTPType.REGISTER));

        verify(emailService).sendOtp(EMAIL, "222222");
        verify(stringValueOps, never()).setIfAbsent(
                eq(otpKey(EMAIL, OTPType.REGISTER)), anyString(), any(Duration.class));
    }

    @Test
    void sendOTP_MixedCaseEmail_UsesNormalizedKeysAndRecipient() {
        stubCooldown(OTPType.REGISTER, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.REGISTER))).thenReturn("222222");

        otpService.sendOTP(sendOtpRequest(RAW_EMAIL, OTPType.REGISTER));

        verify(emailService).sendOtp(EMAIL, "222222");
    }

    @Test
    void sendOTP_NullEmail_ThrowsClearErrorAndTouchesNothing() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.sendOTP(sendOtpRequest(null, OTPType.REGISTER)));

        assertEquals("Email is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void sendForgetPassword_MixedCaseEmail_UsesNormalizedKeysAndRecipient() {
        stubCooldown(OTPType.FORGOT_PASSWORD, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).thenReturn("444444");

        otpService.sendForgetPassword(forgotRequest(RAW_EMAIL));

        verify(emailService).sendOtp(EMAIL, "444444");
    }

    @Test
    void sendOTP_CooldownActive_ThrowsAndDoesNotTouchOtpOrOthersCooldown() {
        stubCooldown(OTPType.REGISTER, false);

        OTPService.OtpCooldownException ex = assertThrows(OTPService.OtpCooldownException.class,
                () -> otpService.sendOTP(sendOtpRequest(OTPType.REGISTER)));

        assertEquals("Wait 30 seconds before trying again", ex.getMessage());
        verify(stringValueOps, never()).get(anyString());
        verify(stringRedisTemplate, never()).delete(anyString());
        verifyNoInteractions(emailService);
    }

    @Test
    void sendOTP_LostRace_UsesOtpStoredByOtherRequest() {
        String key = otpKey(EMAIL, OTPType.REGISTER);
        stubCooldown(OTPType.REGISTER, true);

        // 1st get -> nothing yet; setIfAbsent loses the race; 2nd get -> the winner's OTP
        when(stringValueOps.get(key)).thenReturn(null, "777777");
        when(stringValueOps.setIfAbsent(eq(key), anyString(), eq(FIVE_MIN))).thenReturn(false);

        otpService.sendOTP(sendOtpRequest(OTPType.REGISTER));

        verify(emailService).sendOtp(EMAIL, "777777");
    }

    @Test
    void sendOTP_LostRaceAndKeyStillNull_ThrowsTryAgainAndReleasesCooldown() {
        String key = otpKey(EMAIL, OTPType.REGISTER);
        stubCooldown(OTPType.REGISTER, true);
        when(stringValueOps.get(key)).thenReturn(null);
        when(stringValueOps.setIfAbsent(eq(key), anyString(), eq(FIVE_MIN))).thenReturn(false);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.sendOTP(sendOtpRequest(OTPType.REGISTER)));

        assertEquals("Please try again", ex.getMessage());
        verify(stringRedisTemplate).delete(resendKey(EMAIL, OTPType.REGISTER));
        verifyNoInteractions(emailService);
    }

    @Test
    void sendOTP_OtpTypesUseSeparateKeys() {
        stubCooldown(OTPType.FORGOT_PASSWORD, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).thenReturn("333333");

        otpService.sendOTP(sendOtpRequest(OTPType.FORGOT_PASSWORD));

        verify(stringValueOps).get(otpKey(EMAIL, OTPType.FORGOT_PASSWORD));
        verify(stringValueOps, never()).get(otpKey(EMAIL, OTPType.REGISTER));
        verify(emailService).sendOtp(EMAIL, "333333");
    }

    // -----------------------------------------
    // resendOTP
    // -----------------------------------------

    @Test
    void resendOTP_CooldownActive_ThrowsAndSendsNothing() {
        stubCooldown(OTPType.REGISTER, false);

        OTPService.OtpCooldownException ex = assertThrows(OTPService.OtpCooldownException.class,
                () -> otpService.resendOTP(sendOtpRequest(OTPType.REGISTER)));

        assertEquals("Wait 30 seconds before trying again", ex.getMessage());
        verify(stringValueOps, never()).get(anyString());
        verifyNoInteractions(emailService);
    }

    @Test
    void resendOTP_CooldownKeyReturnsNull_TreatedAsCooldownActive() {
        when(stringValueOps.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(null);

        assertThrows(OTPService.OtpCooldownException.class,
                () -> otpService.resendOTP(sendOtpRequest(OTPType.REGISTER)));
        verifyNoInteractions(emailService);
    }

    @Test
    void resendOTP_OtpMissing_GeneratesStoresWithFiveMinuteTtlAndSends() {
        String otpKey = otpKey(EMAIL, OTPType.REGISTER);
        stubCooldown(OTPType.REGISTER, true);
        when(stringValueOps.get(otpKey)).thenReturn(null);

        otpService.resendOTP(sendOtpRequest(OTPType.REGISTER));

        ArgumentCaptor<String> storedOtp = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> sentOtp = ArgumentCaptor.forClass(String.class);
        verify(stringValueOps).set(eq(otpKey), storedOtp.capture(), eq(FIVE_MIN));
        verify(emailService).sendOtp(eq(EMAIL), sentOtp.capture());
        assertEquals(storedOtp.getValue(), sentOtp.getValue());
    }

    @Test
    void resendOTP_MixedCaseEmail_UsesNormalizedKeysAndRecipient() {
        stubCooldown(OTPType.REGISTER, true);
        when(stringValueOps.get(otpKey(EMAIL, OTPType.REGISTER))).thenReturn("555555");

        otpService.resendOTP(sendOtpRequest(RAW_EMAIL, OTPType.REGISTER));

        verify(emailService).sendOtp(EMAIL, "555555");
    }

    @Test
    void resendOTP_NullEmail_ThrowsClearErrorAndTouchesNothing() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.resendOTP(sendOtpRequest(null, OTPType.REGISTER)));

        assertEquals("Email is required", ex.getMessage());
        verifyNothingTouched();
    }

    // -----------------------------------------
    // verifyOTP
    // -----------------------------------------

    @Test
    void verifyOTP_Success_ConsumesOtpAndClearsAttemptCounter() {
        String key = otpKey(EMAIL, OTPType.REGISTER);
        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringRedisTemplate.delete(key)).thenReturn(true);

        assertDoesNotThrow(() -> otpService.verifyOTP(verifyRequest(OTPType.REGISTER, "123456")));

        verify(stringRedisTemplate).delete(key);
        verify(stringRedisTemplate).delete(key + ":attempts");
        verify(stringValueOps, never()).increment(anyString());
    }

    @Test
    void verifyOTP_MixedCaseEmail_FindsOtpStoredUnderNormalizedEmail() {
        // Regression: OTP was stored under the lower-cased e-mail, verify used the raw one
        // -> "OTP expired" for every user who typed a capital letter.
        String key = otpKey(EMAIL, OTPType.REGISTER);
        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringRedisTemplate.delete(key)).thenReturn(true);

        assertDoesNotThrow(() ->
                otpService.verifyOTP(verifyRequest(RAW_EMAIL, OTPType.REGISTER, "123456")));

        verify(stringRedisTemplate).delete(key);
        verify(stringRedisTemplate).delete(key + ":attempts");
    }

    @Test
    void verifyOTP_NullEmail_ThrowsClearErrorAndTouchesNothing() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.verifyOTP(verifyRequest(null, OTPType.REGISTER, "123456")));

        assertEquals("Email is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void verifyOTP_CorrectOtpButAlreadyConsumedByConcurrentRequest_ThrowsExpired() {
        // Both requests passed get()+equals(); only the one whose DEL removed the key may win.
        String key = otpKey(EMAIL, OTPType.REGISTER);
        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringRedisTemplate.delete(key)).thenReturn(false);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyOTP(verifyRequest(OTPType.REGISTER, "123456")));

        assertEquals("OTP expired", ex.getMessage());
        verify(stringRedisTemplate, never()).delete(key + ":attempts");
    }

    @Test
    void verifyOTP_Expired_Throws() {
        when(stringValueOps.get(otpKey(EMAIL, OTPType.REGISTER))).thenReturn(null);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyOTP(verifyRequest(OTPType.REGISTER, "123456")));

        assertEquals("OTP expired", ex.getMessage());
        verify(stringRedisTemplate, never()).delete(anyString());
        verify(stringValueOps, never()).increment(anyString());
    }

    @Test
    void verifyOTP_FirstWrongAttempt_ThrowsInvalidAndStartsCounterWithOtpRemainingTtl() {
        String key = otpKey(EMAIL, OTPType.REGISTER);
        String attemptsKey = key + ":attempts";
        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringValueOps.increment(attemptsKey)).thenReturn(1L);
        when(stringRedisTemplate.getExpire(key, TimeUnit.SECONDS)).thenReturn(200L);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyOTP(verifyRequest(OTPType.REGISTER, "000000")));

        assertEquals("Invalid OTP", ex.getMessage());
        // counter must not outlive the OTP it belongs to
        verify(stringRedisTemplate).expire(attemptsKey, Duration.ofSeconds(200));
        verify(stringRedisTemplate, never()).delete(anyString());
    }

    @Test
    void verifyOTP_FirstWrongAttempt_UnknownRemainingTtl_FallsBackToFiveMinutes() {
        String key = otpKey(EMAIL, OTPType.REGISTER);
        String attemptsKey = key + ":attempts";
        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringValueOps.increment(attemptsKey)).thenReturn(1L);
        when(stringRedisTemplate.getExpire(key, TimeUnit.SECONDS)).thenReturn(-1L);

        assertThrows(RuntimeException.class,
                () -> otpService.verifyOTP(verifyRequest(OTPType.REGISTER, "000000")));

        verify(stringRedisTemplate).expire(attemptsKey, FIVE_MIN);
    }

    @Test
    void verifyOTP_FourthWrongAttempt_StillInvalidAndOtpKept() {
        String key = otpKey(EMAIL, OTPType.REGISTER);
        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringValueOps.increment(key + ":attempts")).thenReturn(4L);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyOTP(verifyRequest(OTPType.REGISTER, "000000")));

        assertEquals("Invalid OTP", ex.getMessage());
        // expiry is only set on the FIRST failure
        verify(stringRedisTemplate, never()).expire(anyString(), any(Duration.class));
        verify(stringRedisTemplate, never()).delete(anyString());
    }

    @Test
    void verifyOTP_FifthWrongAttempt_LocksOutAndDeletesOtp() {
        String key = otpKey(EMAIL, OTPType.REGISTER);
        String attemptsKey = key + ":attempts";
        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringValueOps.increment(attemptsKey)).thenReturn(5L);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyOTP(verifyRequest(OTPType.REGISTER, "000000")));

        assertEquals("Too many invalid attempts. Please request a new OTP", ex.getMessage());
        verify(stringRedisTemplate).delete(Arrays.asList(key, attemptsKey));
    }

    @Test
    void verifyOTP_NullOtpInRequest_ThrowsInvalid() {
        when(stringValueOps.get(otpKey(EMAIL, OTPType.REGISTER))).thenReturn("123456");

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyOTP(verifyRequest(OTPType.REGISTER, null)));

        assertEquals("Invalid OTP", ex.getMessage());
    }

    // -----------------------------------------
    // verifyForgotPasswordOTP
    // -----------------------------------------

    @Test
    void verifyForgotPasswordOTP_Success_GrantsResetPermissionForTenMinutes() {
        VerifyOTPRequest req = verifyRequest(null, "123456");
        String otpKey = otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
        when(stringValueOps.get(otpKey)).thenReturn("123456");
        when(stringRedisTemplate.delete(otpKey)).thenReturn(true);

        GenericApiResponse response = otpService.verifyForgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());
        assertEquals(OTPType.FORGOT_PASSWORD, req.getOtpType());
        verify(stringRedisTemplate).delete(otpKey);
        verify(stringValueOps).set(resetAllowedKey(EMAIL), "true", TEN_MIN);
    }

    @Test
    void verifyForgotPasswordOTP_MixedCaseEmail_GrantsPermissionUnderNormalizedEmail() {
        VerifyOTPRequest req = verifyRequest(RAW_EMAIL, null, "123456");
        String otpKey = otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
        when(stringValueOps.get(otpKey)).thenReturn("123456");
        when(stringRedisTemplate.delete(otpKey)).thenReturn(true);

        GenericApiResponse response = otpService.verifyForgotPasswordOTP(req);

        assertTrue(response.isResponseCheck());
        // the reset-password step must look for THIS key, so it has to normalize the e-mail too
        verify(stringValueOps).set(resetAllowedKey(EMAIL), "true", TEN_MIN);
    }

    @Test
    void verifyForgotPasswordOTP_NullEmail_ThrowsClearErrorAndTouchesNothing() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.verifyForgotPasswordOTP(verifyRequest(null, null, "123456")));

        assertEquals("Email is required", ex.getMessage());
        verifyNothingTouched();
    }

    @Test
    void verifyForgotPasswordOTP_InvalidOtp_DoesNotGrantResetPermission() {
        VerifyOTPRequest req = verifyRequest(null, "000000");
        when(stringValueOps.get(otpKey(EMAIL, OTPType.FORGOT_PASSWORD))).thenReturn("123456");

        assertThrows(RuntimeException.class, () -> otpService.verifyForgotPasswordOTP(req));

        verify(stringValueOps, never()).set(anyString(), anyString(), any(Duration.class));
        verify(stringRedisTemplate, never()).delete(anyString());
    }

    @Test
    void verifyForgotPasswordOTP_TooManyAttempts_DoesNotGrantResetPermission() {
        VerifyOTPRequest req = verifyRequest(null, "000000");
        String key = otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringValueOps.increment(key + ":attempts")).thenReturn(5L);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyForgotPasswordOTP(req));

        assertEquals("Too many invalid attempts. Please request a new OTP", ex.getMessage());
        verify(stringValueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void verifyForgotPasswordOTP_Expired_DoesNotGrantResetPermission() {
        String key = otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
        VerifyOTPRequest req = verifyRequest(null, "123456");
        when(stringValueOps.get(key)).thenReturn(null);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyForgotPasswordOTP(req));

        assertEquals("OTP expired", ex.getMessage());
        verify(stringValueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void verifyOtp_InvalidOtp_ShouldThrowException() {

        // Arrange
        String key = otpKey(EMAIL, OTPType.REGISTER);
        String attemptsKey = key + ":attempts";
        VerifyOTPRequest req = verifyRequest(OTPType.REGISTER, "000000");

        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringValueOps.increment(attemptsKey)).thenReturn(1L);
        when(stringRedisTemplate.getExpire(key, TimeUnit.SECONDS)).thenReturn(200L);

        //Act + Assert

        RuntimeException ex = assertThrows(
                RuntimeException.class,
                () -> otpService.verifyOTP(req)
        );

        verify(stringValueOps).increment(attemptsKey);
        verify(stringRedisTemplate).expire(attemptsKey, Duration.ofSeconds(200));
        assertEquals("Invalid OTP", ex.getMessage());

    }

    @Test
    void verifyForgotPasswordOtp_wrongOtp_doesNotAllowPasswordReset() {
        String key = otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
        String attemptsKey = key + ":attempts";
        VerifyOTPRequest request = verifyRequest(OTPType.FORGOT_PASSWORD, "000000");

        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringValueOps.increment(attemptsKey)).thenReturn(1L);
        when(stringRedisTemplate.getExpire(key, TimeUnit.SECONDS)).thenReturn(200L);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyForgotPasswordOTP(request));

        assertEquals("Invalid OTP", ex.getMessage());

        // security check: reset ki permission nahi bani
        verify(stringValueOps, never())
                .set(eq(resetAllowedKey(EMAIL)), anyString(), any(Duration.class));
        // asli OTP abhi bhi valid hai (ek galti par jala nahi)
        verify(stringRedisTemplate, never()).delete(key);
        verify(stringRedisTemplate).expire(attemptsKey, Duration.ofSeconds(200));
    }


    @Test
    void verifyForgotPasswordOtp_correctOtp_consumesOtp_andAllowsReset() {
        String key = otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
        String attemptsKey = key + ":attempts";
        VerifyOTPRequest request = verifyRequest(OTPType.FORGOT_PASSWORD, "123456");

        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringRedisTemplate.delete(key)).thenReturn(true);

        GenericApiResponse response = otpService.verifyForgotPasswordOTP(request);

        assertEquals("OTP verified successfully", response.getMessage()); // result
        verify(stringRedisTemplate).delete(key);                          // OTP consume
        verify(stringRedisTemplate).delete(attemptsKey);            // counter saaf
        verify(stringValueOps).set(resetAllowedKey(EMAIL), "true",
                Duration.ofMinutes(10));                                  // asli maqsad
    }

    @Test
    void verifyForgetPasswordOtp_ExpiredOtp_ShouldThrowException() {
        // Arrange
        String key = otpKey(EMAIL, OTPType.FORGOT_PASSWORD);
        VerifyOTPRequest request = verifyRequest(OTPType.FORGOT_PASSWORD, "123456");
        when(stringValueOps.get(key)).thenReturn(null);

        // Act
       RuntimeException exception = assertThrows(RuntimeException.class, () -> otpService.verifyForgotPasswordOTP(request));

       //Assert
        assertEquals("OTP expired", exception.getMessage());
        verify(stringValueOps, never()).increment(anyString());
    }

    @Test
    void verifyOtp_fifthWrongAttempt_locksAndBurnsOtp() {
        String key = otpKey(EMAIL, OTPType.REGISTER);
        String attemptsKey = key + ":attempts";
        VerifyOTPRequest req = verifyRequest(OTPType.REGISTER, "000000");

        when(stringValueOps.get(key)).thenReturn("123456");
        when(stringValueOps.increment(attemptsKey)).thenReturn(5L);
        // getExpire stub yahan NAHI: attempts == 5 par wo branch chalti hi nahi

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> otpService.verifyOTP(req));

        assertEquals("Too many invalid attempts. Please request a new OTP", ex.getMessage());
        verify(stringRedisTemplate).delete(Arrays.asList(key, attemptsKey));
    }



}