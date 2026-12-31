package com.dealership.explanation;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * How a human-reviewed score (reliability, aftermarket support) is written in text. Rubric version 1 calculates
 * scores with decimals and stores them unrounded (CURATION.md); text shows a whole score as it is ("88") and any other
 * score to one decimal place ("65.6"). Only the text is shortened: ranking always uses the stored score.
 * <p>
 * Shoppers are meant to see the band description, never the number (owner, 2026-12-30); until the shopper-facing
 * text is built, the number is what explanations show.
 */
public final class ScoreText {

    private ScoreText() {
    }

    public static String of(BigDecimal score) {
        if (score.stripTrailingZeros().scale() <= 0) {
            return score.setScale(0, RoundingMode.UNNECESSARY).toPlainString();
        }
        return score.setScale(1, RoundingMode.HALF_UP).toPlainString();
    }
}
