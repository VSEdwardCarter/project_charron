package com.charron.api.commercial.web;

import com.charron.api.commercial.domain.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommercialAgreementRequestTest {

    private static CommercialAgreementRequest request(
            String amount
    ) {

        return new CommercialAgreementRequest(

                new CommercialAgreementRequest.TermsRequest(

                        CommercialTerms.SourceType.RATE_CONFIRMATION,

                        CommercialTerms.Status.AGREED,

                        CommercialTerms.CompensationDirection.RECEIVABLE,

                        "RC-001",

                        null,

                        null,

                        "USD",

                        amount,

                        null,

                        null,

                        null,

                        null,

                        null
                ),

                List.of(),

                List.of()
        );
    }

    @Test
    void acceptsExactDecimalCompensation() {

        var input = request("1850.1250").toInput();

        assertEquals(
                new BigDecimal("1850.1250"),
                input.terms().agreedTotal().amount()
        );
    }

    @Test
    void acceptsWholeNumberCompensation() {

        var input = request("1850").toInput();

        assertEquals(
                new BigDecimal("1850.0000"),
                input.terms().agreedTotal().amount()
        );
    }

    @Test
    void acceptsMaximumSupportedAmount() {

        var input = request(
                "999999999999999.9999"
        ).toInput();

        assertEquals(
                new BigDecimal("999999999999999.9999"),
                input.terms().agreedTotal().amount()
        );
    }

    @Test
    void rejectsExponentialNotation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> request("1.85E3").toInput()
        );
    }

    @Test
    void rejectsExcessiveFractionalPrecision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> request("1850.12345").toInput()
        );
    }

    @Test
    void rejectsExcessiveIntegerPrecision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> request(
                        "1000000000000000.0000"
                ).toInput()
        );
    }

    @Test
    void rejectsFormattedCurrencyAmount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> request("$1,850.00").toInput()
        );
    }

    @Test
    void rejectsNegativeAgreedTotal() {

        assertThrows(
                IllegalArgumentException.class,
                () -> request("-1850.00").toInput()
        );
    }

    @Test
    void acceptsNegativeAdjustmentComponent() {

        var original = request("1850");

        var request = new CommercialAgreementRequest(

                original.terms(),

                List.of(),

                List.of(
                        new CommercialAgreementRequest.CompensationRequest(

                                CommercialCompensation.ComponentType.ADJUSTMENT,

                                "Negotiated deduction",

                                "USD",

                                "-50.00"
                        )
                )
        );

        var input = request.toInput();

        assertTrue(
                input.compensation()
                        .getFirst()
                        .money()
                        .isNegative()
        );
    }

    @Test
    void preservesExactMonetaryResponse() {

        var terms = request(
                "1850.1250"
        ).toInput().terms();

        var response =
                CommercialAgreementResponse.TermsResponse.from(
                        terms
                );

        assertEquals(
                "1850.1250",
                response.agreedTotalAmount()
        );

        assertEquals(
                "USD",
                response.currencyCode()
        );
    }
}