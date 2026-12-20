package com.charron.api.commercial.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

public record CommercialMoney(

        String currencyCode,

        BigDecimal amount

) {

    public static final int MAXIMUM_PRECISION = 19;

    public static final int SCALE = 4;

    public CommercialMoney {

        currencyCode = validateCurrency(currencyCode);

        Objects.requireNonNull(
                amount,
                "Monetary amount is required"
        );

        try {

            amount = amount.setScale(

                    SCALE,

                    RoundingMode.UNNECESSARY
            );

        } catch (ArithmeticException exception) {

            throw new IllegalArgumentException(

                    "Monetary amount cannot exceed "
                            + SCALE
                            + " decimal places",

                    exception
            );
        }

        if (amount.precision() > MAXIMUM_PRECISION) {

            throw new IllegalArgumentException(
                    "Monetary amount exceeds supported precision"
            );
        }
    }

    public static String validateCurrency(

            String currencyCode

    ) {

        Objects.requireNonNull(
                currencyCode,
                "Currency code is required"
        );

        if (!currencyCode.matches("[A-Z]{3}")) {

            throw new IllegalArgumentException(
                    "Currency must be an explicit uppercase "
                            + "three-letter currency code"
            );
        }

        Currency currency =
                Currency.getInstance(currencyCode);

        if (currency.getDefaultFractionDigits() < 0) {

            throw new IllegalArgumentException(
                    "Currency does not represent a supported "
                            + "monetary denomination"
            );
        }

        return currency.getCurrencyCode();
    }

    public CommercialMoney add(CommercialMoney other) {

        requireSameCurrency(other);

        return new CommercialMoney(

                currencyCode,

                amount.add(other.amount())
        );
    }

    public CommercialMoney subtract(CommercialMoney other) {

        requireSameCurrency(other);

        return new CommercialMoney(

                currencyCode,

                amount.subtract(other.amount())
        );
    }

    public boolean isNegative() {

        return amount.signum() < 0;
    }

    public boolean isZero() {

        return amount.signum() == 0;
    }

    public CommercialMoney requireNonNegative() {

        if (isNegative()) {

            throw new IllegalArgumentException(
                    "Monetary amount cannot be negative"
            );
        }

        return this;
    }

    private void requireSameCurrency(

            CommercialMoney other

    ) {

        Objects.requireNonNull(other);

        if (!currencyCode.equals(other.currencyCode())) {

            throw new IllegalArgumentException(
                    "Monetary amounts must have matching currencies"
            );
        }
    }
}