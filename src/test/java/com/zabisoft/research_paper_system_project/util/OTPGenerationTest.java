package com.zabisoft.research_paper_system_project.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;


class OTPGenerationTest {

    @Test
    void generateSixDigitOTP(){
        String otp = OTPGeneration.generateOTP();
        assertNotNull(otp);
        assertEquals(6, otp.length());
        assertTrue(otp.matches("\\d{6}"));
    }
}
