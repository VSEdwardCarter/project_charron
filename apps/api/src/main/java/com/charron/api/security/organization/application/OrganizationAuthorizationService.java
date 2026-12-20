package com.charron.api.security.organization.application;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationMembership;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.domain.TenantContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrganizationAuthorizationService {

    private final OrganizationCreationAuthorizationRepository
            creationAuthorizationRepository;

    private final UserRepository userRepository;

    private final OrganizationRepository organizationRepository;

    private final OrganizationMembershipRepository membershipRepository;
    public OrganizationAuthorizationService(
            UserRepository userRepository,
            OrganizationRepository organizationRepository,
            OrganizationMembershipRepository membershipRepository,
            OrganizationCreationAuthorizationRepository
                    creationAuthorizationRepository
    ) {

        this.userRepository =
                Objects.requireNonNull(userRepository);

        this.organizationRepository =
                Objects.requireNonNull(organizationRepository);

        this.membershipRepository =
                Objects.requireNonNull(membershipRepository);

        this.creationAuthorizationRepository =
                Objects.requireNonNull(
                        creationAuthorizationRepository
                );
    }
    public boolean canCreateOrganization(UUID userId) {

        if (userId == null) {
            return false;
        }

        return creationAuthorizationRepository
                .canCreateOrganization(userId);
    }

    public void requireOrganizationCreationPermission(
            CharronPrincipal principal
    ) {

        if (principal == null
                || !canCreateOrganization(principal.getUserId())) {

            throw new AccessDeniedException(
                    "Organization creation authorization required"
            );
        }
    }

    public boolean isAllowed(
            UUID userId,
            UUID organizationId,
            OrganizationPermission permission
    ) {

        if (permission == null) {
            return false;
        }

        return resolveActiveMembership(
                userId,
                organizationId
        )
                .map(membership ->
                        hasPermission(membership, permission)
                )
                .orElse(false);
    }

    public void requirePermission(
            UUID userId,
            UUID organizationId,
            OrganizationPermission permission
    ) {

        if (!isAllowed(
                userId,
                organizationId,
                permission
        )) {

            throw new AccessDeniedException(
                    "Organization access denied"
            );
        }
    }

    private boolean hasPermission(
            OrganizationMembership membership,
            OrganizationPermission permission
    ) {

        return hasPermission(membership.role(), permission);
    }

    private static boolean hasPermission(
            OrganizationRole role,
            OrganizationPermission permission
    ) {

        return switch (role) {

            case OWNER -> switch (permission) {

                case READ_OPERATIONAL_DATA,
                     MANAGE_EQUIPMENT,
                     MANAGE_CARGO,
                     MANAGE_SHIPMENTS,
                     MANAGE_LOCATIONS,
                     MANAGE_GEOGRAPHIC_COMPATIBILITY_POLICY,
                     MANAGE_HANDLING_DURATION_PROFILES,
                     MANAGE_TRAVEL_ESTIMATION_POLICY,
                     READ_COMMERCIAL_DATA,
                     MANAGE_COMMERCIAL_DATA,
                     MANAGE_MOVEMENTS,
                     MANAGE_LOADING_PLANS,
                     ISSUE_MANIFESTS,
                     DELETE_OPERATIONAL_DATA,
                     MANAGE_MEMBERS,
                     MANAGE_ORGANIZATION,
                     TRANSFER_OWNERSHIP,
                     DEACTIVATE_ORGANIZATION -> true;

                default -> false;
            };

            case ADMIN -> switch (permission) {

                case READ_OPERATIONAL_DATA,
                     MANAGE_EQUIPMENT,
                     MANAGE_CARGO,
                     MANAGE_SHIPMENTS,
                     MANAGE_LOCATIONS,
                     MANAGE_GEOGRAPHIC_COMPATIBILITY_POLICY,
                     MANAGE_HANDLING_DURATION_PROFILES,
                     MANAGE_TRAVEL_ESTIMATION_POLICY,
                     READ_COMMERCIAL_DATA,
                     MANAGE_COMMERCIAL_DATA,
                     MANAGE_MOVEMENTS,
                     MANAGE_LOADING_PLANS,
                     ISSUE_MANIFESTS,
                     DELETE_OPERATIONAL_DATA,
                     MANAGE_MEMBERS,
                     MANAGE_ORGANIZATION -> true;

                default -> false;
            };

            case OPERATOR -> switch (permission) {

                case READ_OPERATIONAL_DATA,
                     MANAGE_EQUIPMENT,
                     MANAGE_CARGO,
                     MANAGE_SHIPMENTS,
                     MANAGE_LOCATIONS,
                     MANAGE_MOVEMENTS,
                     MANAGE_LOADING_PLANS,
                     ISSUE_MANIFESTS -> true;

                default -> false;
            };

            case VIEWER ->
                    permission ==
                            OrganizationPermission.READ_OPERATIONAL_DATA;
        };
    }

    public void requirePermission(
            CharronPrincipal principal,
            UUID organizationId,
            OrganizationPermission permission
    ) {

        if (principal == null) {
            throw new AccessDeniedException(
                    "Authentication required"
            );
        }

        requirePermission(
                principal.getUserId(),
                organizationId,
                permission
        );
    }

    private Optional<OrganizationMembership> resolveActiveMembership(
            UUID userId,
            UUID organizationId
    ) {

        if (userId == null || organizationId == null) {
            return Optional.empty();
        }

        boolean activeUser = userRepository
                .findById(userId)
                .map(User::isActive)
                .orElse(false);

        if (!activeUser) {
            return Optional.empty();
        }

        boolean activeOrganization = organizationRepository
                .findById(organizationId)
                .map(Organization::isActive)
                .orElse(false);

        if (!activeOrganization) {
            return Optional.empty();
        }

        return membershipRepository
                .findByOrganizationIdAndUserId(
                        organizationId,
                        userId
                )
                .filter(OrganizationMembership::isActive)
                .filter(membership ->
                        organizationId.equals(membership.organizationId())
                                && userId.equals(membership.userId())
                );
    }

    public TenantContext requireTenantContext(
            CharronPrincipal principal,
            UUID organizationId
    ) {

        if (principal == null) {
            throw new AccessDeniedException(
                    "Authentication required"
            );
        }

        OrganizationMembership membership =
                resolveActiveMembership(
                        principal.getUserId(),
                        organizationId
                )
                        .orElseThrow(() ->
                                new AccessDeniedException(
                                        "Organization access denied"
                                )
                        );

        return new TenantContext(
                membership.userId(),
                membership.organizationId(),
                membership.id(),
                membership.role(),
                permissionsForRole(membership.role())
        );
    }

    public static EnumSet<OrganizationPermission> permissionsForRole(
            OrganizationRole role
    ) {

        Objects.requireNonNull(role);

        EnumSet<OrganizationPermission> permissions =
                EnumSet.noneOf(OrganizationPermission.class);

        for (OrganizationPermission permission :
                OrganizationPermission.values()) {

            if (hasPermission(role, permission)) {

                permissions.add(permission);
            }
        }

        return permissions;
    }
}