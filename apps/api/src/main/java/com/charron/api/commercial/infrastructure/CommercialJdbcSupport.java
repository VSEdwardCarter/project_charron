package com.charron.api.commercial.infrastructure;

import com.charron.api.commercial.domain.CommercialPartyIdentity;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

final class CommercialJdbcSupport {

    private CommercialJdbcSupport() {
    }

    static OffsetDateTime timestamp(Instant instant) {

        return OffsetDateTime.ofInstant(
                instant,
                ZoneOffset.UTC
        );
    }

    static Instant readInstant(
            ResultSet rs,
            String column
    ) throws SQLException {

        return rs.getObject(
                column,
                OffsetDateTime.class
        ).toInstant();
    }

    static CommercialPartyIdentity readIdentity(
            ResultSet rs,
            String nameColumn
    ) throws SQLException {

        return new CommercialPartyIdentity(

                rs.getString(nameColumn),

                rs.getString("country_code"),

                rs.getString("mc_number"),

                rs.getString("dot_number"),

                rs.getString("contact_name"),

                rs.getString("contact_email"),

                rs.getString("contact_phone"),

                rs.getString("billing_address")
        );
    }

    static void requireSingleInsertion(
            int inserted,
            String entity
    ) {

        if (inserted != 1) {

            throw new IllegalStateException(
                    "Expected exactly one "
                            + entity
                            + " insertion"
            );
        }
    }

    static void validatePage(
            int limit,
            long offset,
            int maximum
    ) {

        if (limit < 1 || limit > maximum) {

            throw new IllegalArgumentException(
                    "Page size must be between 1 and "
                            + maximum
            );
        }

        if (offset < 0) {

            throw new IllegalArgumentException(
                    "Page offset cannot be negative"
            );
        }
    }
}