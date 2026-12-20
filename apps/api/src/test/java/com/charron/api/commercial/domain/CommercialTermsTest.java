package com.charron.api.commercial.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static com.charron.api.commercial.domain.CommercialTerms.*;
import static org.junit.jupiter.api.Assertions.*;

class CommercialTermsTest {

    private static CommercialMoney money(
            String currency,
            String amount
    ) {

        return new CommercialMoney(
                currency,
                new BigDecimal(amount)
        );
    }

    private static CommercialTerms terms(
            Status status,
            CompensationDirection direction,
            String currency,
            CommercialMoney total
    ) {

        return new CommercialTerms(

                SourceType.RATE_CONFIRMATION,

                status,

                direction,

                "RC-123",

                "PO-456",

                LocalDate.of(2026, 12, 20),

                currency,

                total,

                "Net 30",

                "USD 50 per hour after two hours",

                "Subject to approval",

                null,

                null
        );
    }

    @Test
    void preservesAgreedReceivableCompensation() {

        var terms = terms(
                Status.AGREED,
                CompensationDirection.RECEIVABLE,
                "USD",
                money("USD", "1850.00")
        );

        assertEquals(
                CompensationDirection.RECEIVABLE,
                terms.compensationDirection()
        );

        assertEquals(
                money("USD", "1850"),
                terms.agreedTotal()
        );

        assertEquals("RC-123", terms.confirmationReference());

        assertEquals("PO-456", terms.purchaseOrderReference());

        assertEquals("Net 30", terms.paymentTerms());
    }

    @Test
    void preservesAgreedPayableCompensation() {

        var terms = terms(
                Status.AGREED,
                CompensationDirection.PAYABLE,
                "USD",
                money("USD", "1200")
        );

        assertEquals(
                CompensationDirection.PAYABLE,
                terms.compensationDirection()
        );

        assertEquals(
                money("USD", "1200"),
                terms.agreedTotal()
        );
    }

    @Test
    void allowsIncompleteDraft() {

        var terms = terms(
                Status.DRAFT,
                CompensationDirection.UNDETERMINED,
                null,
                null
        );

        assertNull(terms.currencyCode());

        assertNull(terms.agreedTotal());
    }

    @Test
    void allowsKnownCurrencyWithoutAgreedTotal() {

        var terms = terms(
                Status.DRAFT,
                CompensationDirection.UNDETERMINED,
                "USD",
                null
        );

        assertEquals("USD", terms.currencyCode());

        assertNull(terms.agreedTotal());
    }

    @Test
    void preservesOfferedCompensationWithoutTreatingItAsAgreed() {

        var terms = terms(
                Status.OFFERED,
                CompensationDirection.RECEIVABLE,
                "USD",
                money("USD", "2200")
        );

        assertEquals(Status.OFFERED, terms.status());

        assertEquals(
                money("USD", "2200"),
                terms.agreedTotal()
        );
    }

    @Test
    void rejectsAgreedRecordWithoutTotal() {

        assertThrows(
                IllegalArgumentException.class,
                () -> terms(
                        Status.AGREED,
                        CompensationDirection.RECEIVABLE,
                        "USD",
                        null
                )
        );
    }

    @Test
    void rejectsAgreedRecordWithoutDeterminedDirection() {

        assertThrows(
                IllegalArgumentException.class,
                () -> terms(
                        Status.AGREED,
                        CompensationDirection.UNDETERMINED,
                        "USD",
                        money("USD", "1850")
                )
        );
    }

    @Test
    void rejectsTotalWithoutExplicitCurrency() {

        assertThrows(
                IllegalArgumentException.class,
                () -> terms(
                        Status.DRAFT,
                        CompensationDirection.UNDETERMINED,
                        null,
                        money("USD", "1850")
                )
        );
    }

    @Test
    void rejectsMismatchedCurrency() {

        assertThrows(
                IllegalArgumentException.class,
                () -> terms(
                        Status.AGREED,
                        CompensationDirection.RECEIVABLE,
                        "USD",
                        money("CAD", "1850")
                )
        );
    }

    @Test
    void rejectsNegativeAgreedTotal() {

        assertThrows(
                IllegalArgumentException.class,
                () -> terms(
                        Status.AGREED,
                        CompensationDirection.RECEIVABLE,
                        "USD",
                        money("USD", "-100")
                )
        );
    }

    @Test
    void allowsExplicitZeroCompensation() {

        var terms = terms(
                Status.AGREED,
                CompensationDirection.RECEIVABLE,
                "USD",
                money("USD", "0")
        );

        assertTrue(terms.agreedTotal().isZero());
    }

    @Test
    void rejectsInvalidCurrencyWithoutAmount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> terms(
                        Status.DRAFT,
                        CompensationDirection.UNDETERMINED,
                        "ZZZ",
                        null
                )
        );
    }

    @Test
    void rejectsMissingStatus() {

        assertThrows(
                NullPointerException.class,
                () -> terms(
                        null,
                        CompensationDirection.RECEIVABLE,
                        "USD",
                        money("USD", "1850")
                )
        );
    }

    @Test
    void rejectsMissingCompensationDirection() {

        assertThrows(
                NullPointerException.class,
                () -> terms(
                        Status.DRAFT,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void retainsVoidedCommercialTerms() {

        var terms = terms(
                Status.VOIDED,
                CompensationDirection.RECEIVABLE,
                "USD",
                money("USD", "1850")
        );

        assertEquals(Status.VOIDED, terms.status());

        assertEquals(
                money("USD", "1850"),
                terms.agreedTotal()
        );
    }
}