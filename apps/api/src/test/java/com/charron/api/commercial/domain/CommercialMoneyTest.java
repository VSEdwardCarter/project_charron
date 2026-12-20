package com.charron.api.commercial.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class CommercialMoneyTest {

    @Test
    void preservesExactDecimalArithmetic() {

        var first = money("USD", "0.10");

        var second = money("USD", "0.20");

        assertEquals(

                money("USD", "0.30"),

                first.add(second)
        );
    }

    @Test
    void normalizesMonetaryScale() {

        assertEquals(

                new BigDecimal("550.0000"),

                money("USD", "550").amount()
        );

        assertEquals(

                money("USD", "550"),

                money("USD", "550.00")
        );
    }

    @Test
    void supportsCommercialCurrencies() {

        for (String currency : new String[] {
                "USD",
                "CAD",
                "MXN",
                "EUR",
                "GBP"
        }) {

            assertEquals(

                    currency,

                    money(currency, "550").currencyCode()
            );
        }
    }

    @Test
    void rejectsUnsupportedCurrency() {

        assertThrows(

                IllegalArgumentException.class,

                () -> money("ZZZ", "550")
        );
    }

    @Test
    void rejectsImplicitCurrencyNormalization() {

        assertThrows(

                IllegalArgumentException.class,

                () -> money("usd", "550")
        );
    }

    @Test
    void rejectsCurrencylessAmounts() {

        assertThrows(

                NullPointerException.class,

                () -> money(null, "550")
        );
    }

    @Test
    void rejectsExcessDecimalPrecisionRatherThanRounding() {

        assertThrows(

                IllegalArgumentException.class,

                () -> money("USD", "1.00001")
        );
    }

    @Test
    void acceptsTrailingZeroesBeyondStoredScale() {

        assertEquals(

                money("USD", "1.2500"),

                money("USD", "1.250000")
        );
    }

    @Test
    void acceptsMaximumSupportedAmount() {

        assertEquals(

                new BigDecimal(
                        "999999999999999.9999"
                ),

                money(
                        "USD",
                        "999999999999999.9999"
                ).amount()
        );
    }

    @Test
    void rejectsAmountsOutsideDatabasePrecision() {

        assertThrows(

                IllegalArgumentException.class,

                () -> money(
                        "USD",
                        "1000000000000000"
                )
        );
    }

    @Test
    void rejectsCrossCurrencyAddition() {

        assertThrows(

                IllegalArgumentException.class,

                () -> money("USD", "100")
                        .add(money("CAD", "100"))
        );
    }

    @Test
    void rejectsCrossCurrencySubtraction() {

        assertThrows(

                IllegalArgumentException.class,

                () -> money("USD", "100")
                        .subtract(money("MXN", "100"))
        );
    }

    @Test
    void supportsNegativeFinancialAdjustments() {

        var difference =
                money("USD", "450")
                        .subtract(money("USD", "550"));

        assertEquals(

                money("USD", "-100"),

                difference
        );

        assertTrue(difference.isNegative());
    }

    @Test
    void enforcesNonnegativeBusinessConstraints() {

        assertThrows(

                IllegalArgumentException.class,

                () -> money("USD", "-25")
                        .requireNonNegative()
        );
    }

    @Test
    void supportsZeroValuedAgreements() {

        var amount = money("USD", "0");

        assertTrue(amount.isZero());

        assertSame(

                amount,

                amount.requireNonNegative()
        );
    }

    private static CommercialMoney money(

            String currency,

            String amount

    ) {

        return new CommercialMoney(

                currency,

                new BigDecimal(amount)
        );
    }
}