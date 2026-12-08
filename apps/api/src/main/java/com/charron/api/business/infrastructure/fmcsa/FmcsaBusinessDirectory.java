package com.charron.api.business.infrastructure.fmcsa;

import com.charron.api.business.application.BusinessDirectory;
import com.charron.api.business.domain.BusinessReference;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

@Repository
@ConditionalOnProperty(
        name = "charron.fmcsa.enabled",
        havingValue = "true"
)
public class FmcsaBusinessDirectory
        implements BusinessDirectory {

    private static final int MAX_RESULTS = 20;

    private static final Pattern USDOT_PATTERN =
            Pattern.compile("[0-9]{1,20}");

    private final JdbcTemplate jdbcTemplate;

    public FmcsaBusinessDirectory(
            @Qualifier("fmcsaJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate =
                Objects.requireNonNull(jdbcTemplate);
    }

    private static final String SELECT_BUSINESS = """
            SELECT
                dot_number,
                legal_name,
                dba_name,
                business_org_desc,
                status_code,
                phy_country,
                phy_street,
                phy_city,
                phy_state,
                phy_zip
            FROM reference.company_census
            """;

    private static final RowMapper<BusinessReference>
            BUSINESS_ROW_MAPPER =
            (rs, rowNum) -> new BusinessReference(
                    "FMCSA",
                    "USDOT",
                    rs.getString("dot_number"),
                    normalize(rs.getString("legal_name")),
                    normalize(rs.getString("dba_name")),
                    normalize(rs.getString("business_org_desc")),
                    normalize(rs.getString("status_code")),
                    normalize(rs.getString("phy_country")),
                    normalize(rs.getString("phy_street")),
                    normalize(rs.getString("phy_city")),
                    normalize(rs.getString("phy_state")),
                    normalize(rs.getString("phy_zip"))
            );

    @Override
    public Optional<BusinessReference> findByRegistration(
            String registrationType,
            String registrationValue
    ) {

        String type = normalize(registrationType);

        if (type == null) {
            throw new IllegalArgumentException(
                    "Registration type is required"
            );
        }

        if (!"USDOT".equals(type.toUpperCase(Locale.ROOT))) {
            return Optional.empty();
        }

        String value = normalize(registrationValue);

        if (value == null
                || !USDOT_PATTERN.matcher(value).matches()) {

            throw new IllegalArgumentException(
                    "Invalid USDOT number"
            );
        }

        List<BusinessReference> results =
                jdbcTemplate.query(
                        SELECT_BUSINESS + """
                                WHERE dot_number = ?
                                """,
                        BUSINESS_ROW_MAPPER,
                        value
                );

        return results.stream().findFirst();
    }

    @Override
    public List<BusinessReference> searchByName(
            String businessName,
            String countryCode,
            String stateProvince
    ) {

        String name = normalize(businessName);

        if (name == null || name.length() < 3) {
            throw new IllegalArgumentException(
                    "Business name must contain at least 3 characters"
            );
        }

        if (name.length() > 255) {
            throw new IllegalArgumentException(
                    "Business name must not exceed 255 characters"
            );
        }

        String searchPattern =
                "%" + escapeLike(
                        name.toUpperCase(Locale.ROOT)
                ) + "%";

        StringBuilder sql = new StringBuilder(
                SELECT_BUSINESS
        );

        List<Object> parameters = new ArrayList<>();

        sql.append("""
                WHERE (
                    upper(legal_name) LIKE ? ESCAPE '!'
                    OR upper(dba_name) LIKE ? ESCAPE '!'
                )
                AND status_code = 'A'
                """);

        parameters.add(searchPattern);
        parameters.add(searchPattern);

        String country = normalize(countryCode);

        if (country != null) {

            country = country.toUpperCase(Locale.ROOT);

            if (!country.matches("[A-Z]{2}")) {
                throw new IllegalArgumentException(
                        "Invalid country code"
                );
            }

            sql.append(" AND phy_country = ?\n");

            parameters.add(country);
        }

        String state = normalize(stateProvince);

        if (state != null) {

            if (state.length() > 120) {
                throw new IllegalArgumentException(
                        "State or province is too long"
                );
            }

            sql.append(" AND phy_state = ?\n");

            parameters.add(
                    state.toUpperCase(Locale.ROOT)
            );
        }

        sql.append("""
                ORDER BY legal_name, dot_number
                LIMIT ?
                """);

        parameters.add(MAX_RESULTS);

        return jdbcTemplate.query(
                sql.toString(),
                BUSINESS_ROW_MAPPER,
                parameters.toArray()
        );
    }

    private static String escapeLike(String value) {

        return value
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
    }

    private static String normalize(String value) {

        if (value == null || value.isBlank()) {
            return null;
        }

        return value.strip();
    }
}