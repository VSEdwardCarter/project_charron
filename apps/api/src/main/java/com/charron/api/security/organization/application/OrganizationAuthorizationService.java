package com.charron.api.security.organization.application;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationMembership;
import com.charron.api.security.organization.domain.OrganizationPermission;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

@Service
public class OrganizationAuthorizationService {

    private final UserRepository userRepository;

    private final OrganizationRepository organizationRepository;

    private final OrganizationMembershipRepository membershipRepository;
    public OrganizationAuthorizationService(
            UserRepository userRepository,
            OrganizationRepository organizationRepository,
            OrganizationMembershipRepository membershipRepository
    ) {

        this.userRepository =
                Objects.requireNonNull(userRepository);

        this.organizationRepository =
                Objects.requireNonNull(organizationRepository);

        this.membershipRepository =
                Objects.requireNonNull(membershipRepository);
    }

    public boolean isAllowed(
            UUID userId,
            UUID organizationId,
            OrganizationPermission permission
    ) {

        if (userId == null
                || organizationId == null
                || permission == null) {

            return false;
        }

        boolean activeUser = userRepository
                .findById(userId)
                .map(User::isActive)
                .orElse(false);

        if (!activeUser) {
            return false;
        }

        boolean activeOrganization = organizationRepository
                .findById(organizationId)
                .map(Organization::isActive)
                .orElse(false);

        if (!activeOrganization) {
            return false;
        }

        return membershipRepository
                .findByOrganizationIdAndUserId(
                        organizationId,
                        userId
                )
                .filter(OrganizationMembership::isActive)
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

        return switch (membership.role()) {

            case OWNER -> switch (permission) {

                case READ_OPERATIONAL_DATA,
                     MANAGE_EQUIPMENT,
                     MANAGE_CARGO,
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
}