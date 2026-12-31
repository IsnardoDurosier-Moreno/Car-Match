package com.dealership.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CarTest {

    private static final BigDecimal MSRP = BigDecimal.valueOf(24500);
    private static final BigDecimal USED_VALUE = BigDecimal.valueOf(22000);

    private Car civic(int modelYear) {
        return new Car(
                "t-" + modelYear, "Honda", "Civic", "Base", modelYear, BodyStyle.SEDAN,
                MSRP, USED_VALUE,
                158, 32, 42, BigDecimal.valueOf(88), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);
    }

    @Test
    void newCarIsPricedAtMsrp() {
        // 2026 - 2026 = 0 -> new
        assertEquals(MSRP, civic(2026).getEffectivePrice(2026));
    }

    @Test
    void usedCarIsPricedAtUsedValue() {
        // 2026 - 2025 = 1 -> used
        assertEquals(USED_VALUE, civic(2025).getEffectivePrice(2026));
    }
}
