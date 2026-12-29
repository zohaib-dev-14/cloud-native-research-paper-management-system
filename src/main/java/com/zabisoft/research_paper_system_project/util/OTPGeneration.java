package com.zabisoft.research_paper_system_project.util;

import java.security.SecureRandom;

public class OTPGeneration {
    private static final SecureRandom random = new SecureRandom();
    public static String generateOTP() {
        // 6 digits + value
        int otp = 100000 + random.nextInt(900000);
        return String.valueOf(otp);
    }
}
