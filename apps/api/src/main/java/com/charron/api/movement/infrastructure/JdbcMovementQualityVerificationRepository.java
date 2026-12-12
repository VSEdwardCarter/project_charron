package com.charron.api.movement.infrastructure;

import com.charron.api.movement.application.MovementQualityVerificationRepository;
import com.charron.api.movement.domain.MovementQualityVerification;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcMovementQualityVerificationRepository
        implements MovementQualityVerificationRepository {

    private final JdbcTemplate jdbcTemplate;

    private static final RowMapper<MovementQualityVerification>
            ROW_MAPPER = (rs, rowNum) ->
            new MovementQualityVerification(
                    rs.getObject("id", UUID.class),
                    rs.getObject("manifest_id", UUID.class),
                    rs.getObject("reviewer_id", UUID.class),
                    rs.getBoolean("equipment_assignment_verified"),
                    rs.getBoolean("equipment_inspection_completed"),
                    rs.getBoolean("cargo_reconciliation_verified"),
                    rs.getBoolean("loading_arrangement_verified"),
                    rs.getBoolean("cargo_securement_verified"),
                    rs.getBoolean("documentation_verified"),
                    rs.getTimestamp("verified_at").toInstant(),
                    rs.getString("remarks")
            );

    public JdbcMovementQualityVerificationRepository(
            @Qualifier("operationalJdbcTemplate")
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    @Override
    public void save(
            UUID organizationId,
            MovementQualityVerification verification
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(verification);

        int rows = jdbcTemplate.update("""
                INSERT INTO movement_quality_verifications (
                    id,
                    manifest_id,
                    reviewer_id,
                    equipment_assignment_verified,
                    equipment_inspection_completed,
                    cargo_reconciliation_verified,
                    loading_arrangement_verified,
                    cargo_securement_verified,
                    documentation_verified,
                    verified_at,
                    remarks
                )
                SELECT
                    ?,
                    mm.id,
                    ?,
                    ?,
                    ?,
                    ?,
                    ?,
                    ?,
                    ?,
                    ?,
                    ?
                FROM movement_manifests mm
                JOIN movements m ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND mm.id = ?
                """,
                verification.id(),
                verification.reviewerId(),
                verification.equipmentAssignmentVerified(),
                verification.equipmentInspectionCompleted(),
                verification.cargoReconciliationVerified(),
                verification.loadingArrangementVerified(),
                verification.cargoSecurementVerified(),
                verification.documentationVerified(),
                Timestamp.from(verification.verifiedAt()),
                verification.remarks(),
                organizationId,
                verification.manifestId()
        );

        if (rows != 1) {
            throw new IllegalStateException(
                    "Manifest not found in organization"
            );
        }
    }

    @Override
    public List<MovementQualityVerification> findByManifestId(
            UUID organizationId,
            UUID manifestId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(manifestId);

        return jdbcTemplate.query("""
                SELECT qv.*
                FROM movement_quality_verifications qv
                JOIN movement_manifests mm
                  ON mm.id = qv.manifest_id
                JOIN movements m
                  ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND mm.id = ?
                ORDER BY qv.verified_at DESC, qv.id DESC
                """,
                ROW_MAPPER,
                organizationId,
                manifestId
        );
    }

    @Override
    public List<MovementQualityVerification> findByReviewerId(
            UUID organizationId,
            UUID reviewerId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(reviewerId);

        return jdbcTemplate.query("""
                SELECT qv.*
                FROM movement_quality_verifications qv
                JOIN movement_manifests mm
                  ON mm.id = qv.manifest_id
                JOIN movements m
                  ON m.id = mm.movement_id
                WHERE m.organization_id = ?
                  AND qv.reviewer_id = ?
                ORDER BY qv.verified_at DESC, qv.id DESC
                """,
                ROW_MAPPER,
                organizationId,
                reviewerId
        );
    }

    @Override
    public boolean existsByManifestId(
            UUID organizationId,
            UUID manifestId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(manifestId);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM movement_quality_verifications qv
                            JOIN movement_manifests mm
                              ON mm.id = qv.manifest_id
                            JOIN movements m
                              ON m.id = mm.movement_id
                            WHERE m.organization_id = ?
                              AND mm.id = ?
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        manifestId
                )
        );
    }

    @Override
    public boolean existsForCurrentOperationalRevision(
            UUID organizationId,
            UUID manifestId
    ) {

        Objects.requireNonNull(organizationId);
        Objects.requireNonNull(manifestId);

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM movement_quality_verifications qv
                            JOIN movement_manifests mm
                              ON mm.id = qv.manifest_id
                            JOIN movements m
                              ON m.id = mm.movement_id
                            WHERE m.organization_id = ?
                              AND mm.id = ?
                              AND qv.operational_revision =
                                  m.operational_revision
                        )
                        """,
                        Boolean.class,
                        organizationId,
                        manifestId
                )
        );
    }
}