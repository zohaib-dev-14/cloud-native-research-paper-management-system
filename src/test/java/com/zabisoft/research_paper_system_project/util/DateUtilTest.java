package com.zabisoft.research_paper_system_project.util;

import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

class DateUtilTest {

    @Test
    void shouldReturnExpirationDateAfter15Minutes() {
        long before = System.currentTimeMillis();

        Date result = DateUtil.expirationDateTime();

        long after = System.currentTimeMillis();

        assertNotNull(result);
        assertTrue(result.getTime() >= before + 15 * 60 * 1000L);
        assertTrue(result.getTime() <= after + 15 * 60 * 1000L);
    }

    @Test
    void shouldReturnCurrentDate() {
        long before = System.currentTimeMillis();

        Date result = DateUtil.currentDate();

        long after = System.currentTimeMillis();

        assertNotNull(result);
        assertTrue(result.getTime() >= before);
        assertTrue(result.getTime() <= after);
    }

    @Test
    void shouldReturnExpiryDateAfterSevenDays() {
        long before = System.currentTimeMillis();

        Date result = DateUtil.expiryDateForSevenDays();

        long after = System.currentTimeMillis();

        assertNotNull(result);
        assertTrue(result.getTime() >= before + 7 * 24 * 60 * 60 * 1000L);
        assertTrue(result.getTime() <= after + 7 * 24 * 60 * 60 * 1000L);
    }
}
