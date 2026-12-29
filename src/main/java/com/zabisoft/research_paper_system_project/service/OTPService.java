//package com.zabisoft.research_paper_system_project.service;
//import com.zabisoft.research_paper_system_project.dto.*;
//
//import static com.zabisoft.research_paper_system_project.helper.KeyHelper.*;
//import static com.zabisoft.research_paper_system_project.util.OTPGeneration.generateOTP;
//
//import com.zabisoft.research_paper_system_project.enums.OTPType;
//import com.zabisoft.research_paper_system_project.interfaces.EmailService;
//import com.zabisoft.research_paper_system_project.repositories.UserRepository;
//import com.zabisoft.research_paper_system_project.response.GenericApiResponse;
//import lombok.RequiredArgsConstructor;
//import org.springframework.data.redis.core.RedisTemplate;
//import org.springframework.data.redis.core.StringRedisTemplate;
//import org.springframework.security.crypto.password.PasswordEncoder;
//import org.springframework.stereotype.Service;
//
//import java.time.Duration;
//import java.util.Arrays;
//import java.util.concurrent.TimeUnit;
//
//@Service
//@RequiredArgsConstructor
//public class OTPService {
//
//    // ---- NEW: constants (static, so Lombok does not add them to the constructor) ----
//    private static final Duration OTP_TTL = Duration.ofMinutes(5);
//    private static final Duration COOLDOWN_TTL = Duration.ofSeconds(30);
//    private static final int MAX_VERIFY_ATTEMPTS = 5;
//    private static final String GENERIC_FORGOT_PASSWORD_MESSAGE = "If the account exists, an OTP will be sent";
//
//    /**
//     * NEW: thrown when the 30s cooldown is active. Still a RuntimeException, so existing
//     * callers/tests that expect RuntimeException keep working. The forgot-password flows catch
//     * this one specifically so they can return a generic response (no account enumeration).
//     */
//    public static class OtpCooldownException extends RuntimeException {
//        public OtpCooldownException() {
//            super("Wait 30 seconds before trying again");
//        }
//    }
//
//    private final EmailService emailService;
//    private final RedisTemplate<String, Object> redisTemplate;
//    private final StringRedisTemplate stringRedisTemplate;
//    private final PasswordEncoder passwordEncoder;
//    private final UserRepository userRepository;
//
//    // ------------------------------------------------------------------------------------
//    // OLD VERSION (kept for reference)
//    // ------------------------------------------------------------------------------------
////    public GenericApiResponse sendRegistrationOTP(RegisterRequest registerRequest) {
////
////
////        PendingRegistration pendingRegisteration = new PendingRegistration();
////        pendingRegisteration.setName(registerRequest.getName());
////        pendingRegisteration.setEmail(registerRequest.getEmail());
////        pendingRegisteration.setPassword(
////                passwordEncoder.encode(registerRequest.getPassword())
////        );
////        pendingRegisteration.setRole(registerRequest.getRole());
////
////        String registrationKey = registrationKey(registerRequest.getEmail());
////
////
////        //hasKey() + set() -> are different and create race conditions so use setIfAbsent
////        // Solving concurrency problem by using setIfAbsent
////
////        Boolean created = redisTemplate.opsForValue().setIfAbsent(registrationKey, pendingRegisteration, Duration.ofMinutes(5));
////
////        if (!Boolean.TRUE.equals(created)){
////            throw new RuntimeException(
////                    "Registration already pending..."
////            );
////        }
////        SendOTPRequest sendOTPRequest = new SendOTPRequest();
////        sendOTPRequest.setEmail(
////                registerRequest.getEmail()
////        );
////        sendOTPRequest.setOtpType(OTPType.REGISTER);
////
////        sendOTP(sendOTPRequest);
////
////        return new GenericApiResponse(
////                true, "OTP sent successfully"
////        );
////    }
//
//    // NEW: (1) rejects already-registered emails, (2) rolls back the pending registration
//    // if the OTP could not be sent, so the user is not blocked for 5 minutes.
//    public GenericApiResponse sendRegistrationOTP(RegisterRequest registerRequest) {
//
//     // changed code so that we can avoid CRLF
//        String sanitizedEmail = registerRequest.getEmail()
//                .replaceAll("[\\r\\n]", "")
//                .trim()
//                .toLowerCase();
//        String sanitizedName = registerRequest.getName()
//                .replaceAll("[\\r\\n]", "")
//                .trim();
//
//
//        if (userRepository.existsByEmail(sanitizedEmail)) {
//            throw new RuntimeException("Email already registered");
//        }
//
//        PendingRegistration pendingRegisteration = new PendingRegistration();
//        pendingRegisteration.setName(sanitizedName);
//        pendingRegisteration.setEmail(sanitizedEmail);
//        pendingRegisteration.setPassword(
//                passwordEncoder.encode(registerRequest.getPassword())
//        );
//        pendingRegisteration.setRole(registerRequest.getRole());
//
//        String registrationKey = registrationKey(sanitizedEmail);
//
//        //hasKey() + set() -> are different and create race conditions so use setIfAbsent
//        // Solving concurrency problem by using setIfAbsent
//        Boolean created = redisTemplate.opsForValue()
//                .setIfAbsent(registrationKey, pendingRegisteration, OTP_TTL);
//
//        if (!Boolean.TRUE.equals(created)) {
//            throw new RuntimeException(
//                    "Registration already pending..."
//            );
//        }
//
//        SendOTPRequest sendOTPRequest = new SendOTPRequest();
//        sendOTPRequest.setEmail(
//                sanitizedEmail
//        );
//        sendOTPRequest.setOtpType(OTPType.REGISTER);
//
//        try {
//            sendOTP(sendOTPRequest);
//        } catch (RuntimeException ex) {
//            // roll back so the user can retry immediately
//            redisTemplate.delete(registrationKey);
//            stringRedisTemplate.delete(otpKey(sanitizedEmail, OTPType.REGISTER));
//            throw ex;
//        }
//
//        return new GenericApiResponse(
//                true, "OTP sent successfully"
//        );
//    }
//
//    public GenericApiResponse resendRegistrationOTP(SendOTPRequest request) {
//        String registrationKey = registrationKey(request.getEmail());
//        if (!Boolean.TRUE.equals(redisTemplate.hasKey(registrationKey))) {
//            throw new RuntimeException("Registration expired");
//        }
//
//        request.setOtpType(OTPType.REGISTER);
//        resendOTP(request);
//        return new GenericApiResponse(
//                true,
//                "OTP resent successfully"
//        );
//    }
//
//    // ------------------------------------------------------------------------------------
//    // OLD VERSION (kept for reference)
//    // ------------------------------------------------------------------------------------
////    public GenericApiResponse forgotPasswordOTP(SendForgetPasswordOTP sendForgetPasswordOTP) {
////        if (!userRepository.existsByEmail(sendForgetPasswordOTP.getEmail())) {
////            throw new RuntimeException("User doesn't exist");
////        }
////        sendForgetPassword(sendForgetPasswordOTP);
////        return new GenericApiResponse(
////                true,
////                "OTP sent successfully"
////        );
////    }
//
//    // NEW: same generic response whether or not the account exists (no user enumeration).
//    public GenericApiResponse forgotPasswordOTP(SendForgetPasswordOTP sendForgetPasswordOTP) {
//        if (!userRepository.existsByEmail(sendForgetPasswordOTP.getEmail())) {
//            return new GenericApiResponse(true, GENERIC_FORGOT_PASSWORD_MESSAGE);
//        }
//        try {
//            sendForgetPassword(sendForgetPasswordOTP);
//        } catch (OtpCooldownException ignored) {
//            // do not reveal that the account exists via a different error
//        }
//        return new GenericApiResponse(
//                true,
//                GENERIC_FORGOT_PASSWORD_MESSAGE
//        );
//    }
//
////    public GenericApiResponse resendForgotPasswordOTP(SendOTPRequest sendOTPRequest) {
////        if (!userRepository.existsByEmail(sendOTPRequest.getEmail())) {
////            throw new RuntimeException("User doesn't exist");
////        }
////        sendOTPRequest.setOtpType(OTPType.FORGOT_PASSWORD);
////         resendOTP(sendOTPRequest);
////         return new GenericApiResponse(
////                 true,
////                 "OTP resent successfully"
////         );
////    }
//
//    // ------------------------------------------------------------------------------------
//    // PREVIOUS VERSION (kept for reference)
//    // ------------------------------------------------------------------------------------
////public GenericApiResponse resendForgotPasswordOTP(SendOTPRequest request) {
////
////    if (!userRepository.existsByEmail(request.getEmail())) {
////        // Public API par account existence reveal mat karo
////        return new GenericApiResponse(
////                true,
////                "If the account exists, an OTP will be sent"
////        );
////    }
////
////    request.setOtpType(OTPType.FORGOT_PASSWORD);
////
////    resendOTP(request);
////
////    return new GenericApiResponse(
////            true,
////            "If the account exists, an OTP will be sent"
////    );
////}
//
//    // NEW: cooldown no longer leaks that the account exists.
//    public GenericApiResponse resendForgotPasswordOTP(SendOTPRequest request) {
//
//        if (!userRepository.existsByEmail(request.getEmail())) {
//            // Public API par account existence reveal mat karo
//            return new GenericApiResponse(
//                    true,
//                    GENERIC_FORGOT_PASSWORD_MESSAGE
//            );
//        }
//
//        request.setOtpType(OTPType.FORGOT_PASSWORD);
//
//        try {
//            resendOTP(request);
//        } catch (OtpCooldownException ignored) {
//            // same response as "account does not exist"
//        }
//
//        return new GenericApiResponse(
//                true,
//                GENERIC_FORGOT_PASSWORD_MESSAGE
//        );
//    }
//
//    public GenericApiResponse verifyForgotPasswordOTP(VerifyOTPRequest verifyOTPRequest) {
//        verifyOTPRequest.setOtpType(OTPType.FORGOT_PASSWORD);
//        verifyOTP(verifyOTPRequest);
//        String resetAllowedKey = resetAllowedKey(verifyOTPRequest.getEmail());
//        stringRedisTemplate.opsForValue().set(resetAllowedKey, "true", Duration.ofMinutes(10));
//        return new GenericApiResponse(
//                true,
//                "OTP verified successfully"
//        );
//    }
//
//
//    //    public void sendForgetPassword(SendForgetPasswordOTP sendForgetPasswordOTP) {
////
////        String key = otpKey(
////                sendForgetPasswordOTP.getEmail(),
////                OTPType.FORGOT_PASSWORD
////        );
////
////        // Check if an OTP already exists
////        String existingOTP = stringRedisTemplate.opsForValue().get(key);
////
////        if (existingOTP != null) {
////            emailService.sendOtp(
////                    sendForgetPasswordOTP.getEmail(),
////                    existingOTP
////            );
////            return;
////        }
////
////
////        // Generate a new OTP
////        String generatedOTP = generateOTP();
////
////        // Atomically store OTP only if key does not exist
////        Boolean created = stringRedisTemplate.opsForValue()
////                .setIfAbsent(
////                        key,
////                        generatedOTP,
////                        Duration.ofMinutes(5)
////                );
////
////        String otpToSend;
////
////        if (Boolean.TRUE.equals(created)) {
////            otpToSend = generatedOTP;
////        } else {
////            // Another request may have stored an OTP first
////            otpToSend = stringRedisTemplate.opsForValue().get(key);
////
////            if (otpToSend == null) {
////                throw new RuntimeException("Please try again");
////            }
////        }
////
////        emailService.sendOtp(
////                sendForgetPasswordOTP.getEmail(),
////                otpToSend
////        );
////    }
////
////    public void sendOTP(SendOTPRequest sendOTPRequest) {
////        String key = otpKey(sendOTPRequest.getEmail(), sendOTPRequest.getOtpType());
////
////        // check existing otp
////        String existingOTP = stringRedisTemplate.opsForValue().get(key);
////
////        if (existingOTP != null) {
////            emailService.sendOtp(sendOTPRequest.getEmail(), existingOTP);
////            return;
////        }
////
////        String generatedOTP = generateOTP();
////
////        Boolean created = stringRedisTemplate.opsForValue()
////                .setIfAbsent(key, generatedOTP, Duration.ofMinutes(5));
////
////        String otpToSend;
////
////        if (Boolean.TRUE.equals(created)) {
////            otpToSend = generatedOTP;
////        } else {
////            otpToSend = stringRedisTemplate.opsForValue().get(key);
////
////            if (otpToSend == null) {
////                throw new RuntimeException("Please try again");
////            }
////        }
////
////        emailService.sendOtp(sendOTPRequest.getEmail(), otpToSend);
////
////
////    }
//    public void sendForgetPassword(SendForgetPasswordOTP sendForgetPasswordOTP) {
//        processAndSendOtp(sendForgetPasswordOTP.getEmail(), OTPType.FORGOT_PASSWORD);
//    }
//
//    public void sendOTP(SendOTPRequest sendOTPRequest) {
//        processAndSendOtp(sendOTPRequest.getEmail(), sendOTPRequest.getOtpType());
//    }
//
//    // ------------------------------------------------------------------------------------
//    // PREVIOUS VERSION (kept for reference)
//    // ------------------------------------------------------------------------------------
////    private void processAndSendOtp(String email, OTPType otpType) {
////        String key = otpKey(email, otpType);
////
////        String existingOTP = stringRedisTemplate.opsForValue().get(key);
////        if (existingOTP != null) {
////            emailService.sendOtp(email, existingOTP);
////            return;
////        }
////
////        String generatedOTP = generateOTP();
////        Boolean created = stringRedisTemplate.opsForValue()
////                .setIfAbsent(key, generatedOTP, Duration.ofMinutes(5));
////
////        String otpToSend = Boolean.TRUE.equals(created)
////                ? generatedOTP
////                : stringRedisTemplate.opsForValue().get(key);
////
////        if (otpToSend == null) {
////            throw new RuntimeException("Please try again");
////        }
////
////        emailService.sendOtp(email, otpToSend);
////    }
//
//    // NEW: adds a 30s cooldown on the FIRST send too (stops inbox spamming), and releases the
//    // cooldown if the e-mail could not be sent so the user can retry.
//    private void processAndSendOtp(String email, OTPType otpType) {
//        String key = otpKey(email, otpType);
//        String cooldownKey = resendKey(email, otpType);
//
//        Boolean cooldownCreated = stringRedisTemplate.opsForValue()
//                .setIfAbsent(cooldownKey, "1", COOLDOWN_TTL);
//        if (!Boolean.TRUE.equals(cooldownCreated)) {
//            throw new OtpCooldownException();
//        }
//
//        try {
//            String existingOTP = stringRedisTemplate.opsForValue().get(key);
//            if (existingOTP != null) {
//                emailService.sendOtp(email, existingOTP);
//                return;
//            }
//
//            String generatedOTP = generateOTP();
//            Boolean created = stringRedisTemplate.opsForValue()
//                    .setIfAbsent(key, generatedOTP, OTP_TTL);
//
//            String otpToSend = Boolean.TRUE.equals(created)
//                    ? generatedOTP
//                    : stringRedisTemplate.opsForValue().get(key);
//
//            if (otpToSend == null) {
//                throw new RuntimeException("Please try again");
//            }
//
//            emailService.sendOtp(email, otpToSend);
//        } catch (RuntimeException ex) {
//            stringRedisTemplate.delete(cooldownKey);
//            throw ex;
//        }
//    }
//
//
//    public void resendOTP(SendOTPRequest sendOTPRequest) {
//        String otpKey = otpKey(sendOTPRequest.getEmail(), sendOTPRequest.getOtpType());
//        String resendKey = resendKey(sendOTPRequest.getEmail(), sendOTPRequest.getOtpType());
//
////        Boolean allowed = stringRedisTemplate.opsForValue()
////                .setIfAbsent(
////                        resendKey,
////                        "1",
////                        Duration.ofSeconds(30)
////                );
////
////        if (!Boolean.TRUE.equals(allowed)) {
////            throw new RuntimeException(
////                    "Wait 30 seconds before trying again"
////            );
////        }
//        Boolean cooldownCreated = stringRedisTemplate.opsForValue()
//                .setIfAbsent(resendKey, "1", COOLDOWN_TTL);
//
//        if (!Boolean.TRUE.equals(cooldownCreated)) {
////            throw new RuntimeException("Wait 30 seconds before trying again");
//            throw new OtpCooldownException(); // NEW: same message, dedicated type
//        }
//        String otp = stringRedisTemplate.opsForValue().get(otpKey);
//        if (otp == null) {
//            otp = generateOTP();
//            stringRedisTemplate.opsForValue().set(otpKey, otp, OTP_TTL);
//        }
//        emailService.sendOtp(sendOTPRequest.getEmail(), otp);
//    }
//
//    // ------------------------------------------------------------------------------------
//    // OLD VERSION (kept for reference)
//    // ------------------------------------------------------------------------------------
////    public void verifyOTP(VerifyOTPRequest verifyOTPRequest) {
////        String key = otpKey(verifyOTPRequest.getEmail(), verifyOTPRequest.getOtpType());
////        String storedOTP = stringRedisTemplate.opsForValue().get(key);
////
////        if(storedOTP == null) {
////
////            throw new RuntimeException(
////                    "OTP expired"
////            );
////        }
////
////        if(!storedOTP.equals(
////                verifyOTPRequest.getOtp()
////        )) {
////            throw new RuntimeException(
////                    "Invalid OTP"
////            );
////        }
////        stringRedisTemplate.delete(key);
////    }
//
//    // NEW: (1) max 5 wrong attempts per OTP (brute-force protection),
//    //      (2) the OTP is consumed atomically: Redis DEL returns true for only ONE caller,
//    //          so two concurrent requests can no longer both verify the same OTP.
//    public void verifyOTP(VerifyOTPRequest verifyOTPRequest) {
//        String key = otpKey(verifyOTPRequest.getEmail(), verifyOTPRequest.getOtpType());
//        String attemptsKey = key + ":attempts";
//        String storedOTP = stringRedisTemplate.opsForValue().get(key);
//
//        if (storedOTP == null) {
//
//            throw new RuntimeException(
//                    "OTP expired"
//            );
//        }
//
//        if (!storedOTP.equals(
//                verifyOTPRequest.getOtp()
//        )) {
//            Long attempts = stringRedisTemplate.opsForValue().increment(attemptsKey);
//
//            if (attempts != null && attempts == 1L) {
//                // attempts counter must not outlive the OTP it belongs to
//                Long remaining = stringRedisTemplate.getExpire(key, TimeUnit.SECONDS);
//                Duration ttl = (remaining != null && remaining > 0)
//                        ? Duration.ofSeconds(remaining)
//                        : OTP_TTL;
//                stringRedisTemplate.expire(attemptsKey, ttl);
//            }
//
//            if (attempts != null && attempts >= MAX_VERIFY_ATTEMPTS) {
//                stringRedisTemplate.delete(Arrays.asList(key, attemptsKey));
//                throw new RuntimeException(
//                        "Too many invalid attempts. Please request a new OTP"
//                );
//            }
//
//            throw new RuntimeException(
//                    "Invalid OTP"
//            );
//        }
//
//        // atomic consume: only the request whose DEL actually removed the key succeeds
//        Boolean consumed = stringRedisTemplate.delete(key);
//        if (!Boolean.TRUE.equals(consumed)) {
//            throw new RuntimeException("OTP expired");
//        }
//        stringRedisTemplate.delete(attemptsKey);
//    }
//}


package com.zabisoft.research_paper_system_project.service;

import com.zabisoft.research_paper_system_project.dto.*;

import static com.zabisoft.research_paper_system_project.helper.KeyHelper.*;
import static com.zabisoft.research_paper_system_project.util.OTPGeneration.generateOTP;

import com.zabisoft.research_paper_system_project.enums.OTPType;
import com.zabisoft.research_paper_system_project.exception.InvalidOtpException;
import com.zabisoft.research_paper_system_project.interfaces.EmailService;
import com.zabisoft.research_paper_system_project.repositories.UserRepository;
import com.zabisoft.research_paper_system_project.response.GenericApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class OTPService {

    // static, so Lombok does not add them to the constructor
    private static final Duration OTP_TTL = Duration.ofMinutes(5);
    private static final Duration COOLDOWN_TTL = Duration.ofSeconds(30);
    private static final Duration RESET_ALLOWED_TTL = Duration.ofMinutes(10);
    private static final int MAX_VERIFY_ATTEMPTS = 5;
    private static final String GENERIC_FORGOT_PASSWORD_MESSAGE = "If the account exists, an OTP will be sent";

    /**
     * Thrown when the 30s cooldown is active. Still a RuntimeException, so existing callers keep
     * working. The forgot-password flows catch this one specifically so they can return a generic
     * response (no account enumeration).
     */
    public static class OtpCooldownException extends RuntimeException {
        public OtpCooldownException() {
            super("Wait 30 seconds before trying again");
        }
    }

    // Field order matters: the unit test builds this class manually with the same order.
    private final EmailService emailService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final PasswordEncoder passwordEncoder;
    private final UserRepository userRepository;

    // ------------------------------------------------------------------------------------
    // Input normalization (single place, used by EVERY public method that takes an email)
    // ------------------------------------------------------------------------------------

    /** Strips CR/LF (header injection), trims and lower-cases. Idempotent. */
    private String normalizeEmail(String email) {
        if (email == null) {
            throw new IllegalArgumentException("Email is required");
        }
        String normalized = email.replaceAll("[\\r\\n]", "").trim().toLowerCase();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Email is required");
        }
        return normalized;
    }

    private String normalizeName(String name) {
        if (name == null) {
            throw new IllegalArgumentException("Name is required");
        }
        String normalized = name.replaceAll("[\\r\\n]", "").trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Name is required");
        }
        return normalized;
    }

    // ------------------------------------------------------------------------------------
    // Registration
    // ------------------------------------------------------------------------------------

    // (1) rejects already-registered emails, (2) rolls back the pending registration
    // if the OTP could not be sent, so the user is not blocked for 5 minutes.
    public GenericApiResponse sendRegistrationOTP(RegisterRequest registerRequest) {

        String email = normalizeEmail(registerRequest.getEmail());
        String name = normalizeName(registerRequest.getName());

        if (userRepository.existsByEmail(email)) {
            throw new RuntimeException("Email already registered");
        }

        PendingRegistration pendingRegistration = new PendingRegistration();
        pendingRegistration.setName(name);
        pendingRegistration.setEmail(email);
        pendingRegistration.setPassword(
                passwordEncoder.encode(registerRequest.getPassword())
        );
        pendingRegistration.setRole(registerRequest.getRole());

        String registrationKey = registrationKey(email);

        // hasKey() + set() are two steps and create race conditions, so use atomic setIfAbsent
        Boolean created = redisTemplate.opsForValue()
                .setIfAbsent(registrationKey, pendingRegistration, OTP_TTL);

        if (!Boolean.TRUE.equals(created)) {
            throw new RuntimeException("Registration already pending...");
        }

        SendOTPRequest sendOTPRequest = new SendOTPRequest();
        sendOTPRequest.setEmail(email);
        sendOTPRequest.setOtpType(OTPType.REGISTER);

        try {
            sendOTP(sendOTPRequest);
        } catch (RuntimeException ex) {
            // roll back so the user can retry immediately
            redisTemplate.delete(registrationKey);
            stringRedisTemplate.delete(otpKey(email, OTPType.REGISTER));
            throw ex;
        }

        return new GenericApiResponse(true, "OTP sent successfully");
    }

    public GenericApiResponse resendRegistrationOTP(SendOTPRequest request) {
        String email = normalizeEmail(request.getEmail());

        if (!Boolean.TRUE.equals(redisTemplate.hasKey(registrationKey(email)))) {
            throw new RuntimeException("Registration expired");
        }

        request.setOtpType(OTPType.REGISTER);
        resendOTP(request);
        return new GenericApiResponse(true, "OTP resent successfully");
    }

    // ------------------------------------------------------------------------------------
    // Forgot password
    // ------------------------------------------------------------------------------------

    // Same generic response whether or not the account exists (no user enumeration).
    public GenericApiResponse forgotPasswordOTP(SendForgetPasswordOTP sendForgetPasswordOTP) {
        String email = normalizeEmail(sendForgetPasswordOTP.getEmail());

        if (!userRepository.existsByEmail(email)) {
            return new GenericApiResponse(true, GENERIC_FORGOT_PASSWORD_MESSAGE);
        }
        try {
            sendForgetPassword(sendForgetPasswordOTP);
        } catch (OtpCooldownException ignored) {
            // do not reveal that the account exists via a different error
        }
        return new GenericApiResponse(true, GENERIC_FORGOT_PASSWORD_MESSAGE);
    }

    // Cooldown does not leak that the account exists.
    public GenericApiResponse resendForgotPasswordOTP(SendOTPRequest request) {
        String email = normalizeEmail(request.getEmail());

        if (!userRepository.existsByEmail(email)) {
            // Public API: do not reveal account existence
            return new GenericApiResponse(true, GENERIC_FORGOT_PASSWORD_MESSAGE);
        }

        request.setOtpType(OTPType.FORGOT_PASSWORD);

        try {
            resendOTP(request);
        } catch (OtpCooldownException ignored) {
            // same response as "account does not exist"
        }

        return new GenericApiResponse(true, GENERIC_FORGOT_PASSWORD_MESSAGE);
    }

    public GenericApiResponse verifyForgotPasswordOTP(VerifyOTPRequest verifyOTPRequest) {
        String email = normalizeEmail(verifyOTPRequest.getEmail());

        verifyOTPRequest.setOtpType(OTPType.FORGOT_PASSWORD);
        verifyOTP(verifyOTPRequest);

        stringRedisTemplate.opsForValue()
                .set(resetAllowedKey(email), "true", RESET_ALLOWED_TTL);
        return new GenericApiResponse(true, "OTP verified successfully");
    }

    // ------------------------------------------------------------------------------------
    // Send / resend / verify
    // ------------------------------------------------------------------------------------

    public void sendForgetPassword(SendForgetPasswordOTP sendForgetPasswordOTP) {
        processAndSendOtp(normalizeEmail(sendForgetPasswordOTP.getEmail()), OTPType.FORGOT_PASSWORD);
    }

    public void sendOTP(SendOTPRequest sendOTPRequest) {
        processAndSendOtp(normalizeEmail(sendOTPRequest.getEmail()), sendOTPRequest.getOtpType());
    }

    // 30s cooldown on the FIRST send too (stops inbox spamming); the cooldown is released if the
    // e-mail could not be sent so the user can retry. Expects an already normalized e-mail.
    private void processAndSendOtp(String email, OTPType otpType) {
        String key = otpKey(email, otpType);
        String cooldownKey = resendKey(email, otpType);

        Boolean cooldownCreated = stringRedisTemplate.opsForValue()
                .setIfAbsent(cooldownKey, "1", COOLDOWN_TTL);
        if (!Boolean.TRUE.equals(cooldownCreated)) {
            throw new OtpCooldownException();
        }

        try {
            String existingOTP = stringRedisTemplate.opsForValue().get(key);
            if (existingOTP != null) {
                emailService.sendOtp(email, existingOTP);
                return;
            }

            String generatedOTP = generateOTP();
            Boolean created = stringRedisTemplate.opsForValue()
                    .setIfAbsent(key, generatedOTP, OTP_TTL);

            String otpToSend = Boolean.TRUE.equals(created)
                    ? generatedOTP
                    : stringRedisTemplate.opsForValue().get(key);

            if (otpToSend == null) {
                throw new RuntimeException("Please try again");
            }

            emailService.sendOtp(email, otpToSend);
        } catch (RuntimeException ex) {
            stringRedisTemplate.delete(cooldownKey);
            throw ex;
        }
    }

    public void resendOTP(SendOTPRequest sendOTPRequest) {
        String email = normalizeEmail(sendOTPRequest.getEmail());
        String otpKey = otpKey(email, sendOTPRequest.getOtpType());
        String resendKey = resendKey(email, sendOTPRequest.getOtpType());

        Boolean cooldownCreated = stringRedisTemplate.opsForValue()
                .setIfAbsent(resendKey, "1", COOLDOWN_TTL);

        if (!Boolean.TRUE.equals(cooldownCreated)) {
            throw new OtpCooldownException();
        }

        String otp = stringRedisTemplate.opsForValue().get(otpKey);
        if (otp == null) {
            otp = generateOTP();
            stringRedisTemplate.opsForValue().set(otpKey, otp, OTP_TTL);
        }
        emailService.sendOtp(email, otp);
    }

    // (1) max 5 wrong attempts per OTP (brute-force protection),
    // (2) the OTP is consumed atomically: Redis DEL returns true for only ONE caller,
    //     so two concurrent requests can no longer both verify the same OTP.
    public void verifyOTP(VerifyOTPRequest verifyOTPRequest) {
        String email = normalizeEmail(verifyOTPRequest.getEmail());
        String key = otpKey(email, verifyOTPRequest.getOtpType());
        String attemptsKey = key + ":attempts";
        String storedOTP = stringRedisTemplate.opsForValue().get(key);

        if (storedOTP == null) {
            throw new InvalidOtpException("OTP expired");
        }

        if (!storedOTP.equals(verifyOTPRequest.getOtp())) {
            Long attempts = stringRedisTemplate.opsForValue().increment(attemptsKey);

            if (attempts != null && attempts == 1L) {
                // attempts counter must not outlive the OTP it belongs to
                Long remaining = stringRedisTemplate.getExpire(key, TimeUnit.SECONDS);
                Duration ttl = (remaining != null && remaining > 0)
                        ? Duration.ofSeconds(remaining)
                        : OTP_TTL;
                stringRedisTemplate.expire(attemptsKey, ttl);
            }

            if (attempts != null && attempts >= MAX_VERIFY_ATTEMPTS) {
                stringRedisTemplate.delete(Arrays.asList(key, attemptsKey));
                throw new InvalidOtpException("Too many invalid attempts. Please request a new OTP");
            }

            throw new InvalidOtpException("Invalid OTP");
        }

        // atomic consume: only the request whose DEL actually removed the key succeeds
        Boolean consumed = stringRedisTemplate.delete(key);
        if (!Boolean.TRUE.equals(consumed)) {
            throw new RuntimeException("OTP expired");
        }
        stringRedisTemplate.delete(attemptsKey);
    }
}