package com.dealership.explanation;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** How a human-reviewed score is written in text: whole scores as they are, any other to one decimal place. */
class ScoreTextTest {

    @Test
    void aWholeScoreIsWrittenAsItIs() {
        assertEquals("88", ScoreText.of(new BigDecimal("88")));
        assertEquals("88", ScoreText.of(new BigDecimal("88.000")));
    }

    @Test
    void aCalculatedScoreIsWrittenToOneDecimalPlace() {
        assertEquals("65.6", ScoreText.of(new BigDecimal("65.625")));   // the owner's example
        assertEquals("80.8", ScoreText.of(new BigDecimal("80.76923076923076923077")));
        assertEquals("72.5", ScoreText.of(new BigDecimal("72.5")));
    }
}
