package com.charron.api.security.authentication.web;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.domain.User;
import com.charron.api.security.organization.application.OrganizationRepository;
import com.charron.api.security.organization.application.OrganizationMembershipRepository;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationMembership;
import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class SessionController {

    private final UserRepository userRepository;

    private final OrganizationRepository organizationRepository;

    private final OrganizationMembershipRepository membershipRepository;

    private final OrganizationAuthorizationService authorizationService;

    private final Environment environment;

    private final boolean registrationEnabled;

    public SessionController(
            UserRepository userRepository,
            OrganizationRepository organizationRepository,
            OrganizationMembershipRepository membershipRepository,
            OrganizationAuthorizationService authorizationService,
            Environment environment,

            @Value("${charron.auth.registration-enabled:false}")
            boolean registrationEnabled
    ) {

        this.userRepository = userRepository;
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.authorizationService = authorizationService;
        this.environment = environment;
        this.registrationEnabled = registrationEnabled;
    }

    @GetMapping("/session")
    public ResponseEntity<SessionResponse> getSession(
            @AuthenticationPrincipal CharronPrincipal principal
    ) {

        if (principal == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED
            );
        }

        User user = userRepository
                .findById(principal.getUserId())
                .filter(User::isActive)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED
                        )
                );

        List<OrganizationAccess> organizations =
                membershipRepository
                        .findByUserId(user.id())
                        .stream()
                        .filter(OrganizationMembership::isActive)
                        .map(this::resolveOrganizationAccess)
                        .flatMap(Optional::stream)
                        .sorted(
                                Comparator.comparing(
                                        OrganizationAccess::name,
                                        String.CASE_INSENSITIVE_ORDER
                                ).thenComparing(
                                        OrganizationAccess::id
                                )
                        )
                        .toList();

        SessionResponse session = new SessionResponse(
                user.id(),
                user.email(),
                user.displayName(),
                authorizationService.canCreateOrganization(user.id()),
                organizations
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(session);
    }

    private Optional<OrganizationAccess> resolveOrganizationAccess(
            OrganizationMembership membership
    ) {

        return organizationRepository
                .findById(membership.organizationId())
                .filter(Organization::isActive)
                .map(organization -> {

                    List<OrganizationPermission> permissions =
                            Arrays.stream(
                                            OrganizationPermission.values()
                                    )
                                    .filter(permission ->
                                            authorizationService.isAllowed(
                                                    membership.userId(),
                                                    organization.id(),
                                                    permission
                                            )
                                    )
                                    .toList();

                    return new OrganizationAccess(
                            organization.id(),
                            organization.name(),
                            membership.role(),
                            permissions
                    );
                })
                .filter(access -> access.permissions().contains(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                ));
    }

    @GetMapping("/csrf")
    public ResponseEntity<CsrfResponse> getCsrf(
            CsrfToken csrfToken
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(
                        csrfToken.getToken(),
                        csrfToken.getHeaderName(),
                        csrfToken.getParameterName()
                ));
    }

    @GetMapping("/providers")
    public ResponseEntity<AuthenticationProviders> getProviders() {

        boolean googleEnabled = environment.acceptsProfiles(
                Profiles.of("google")
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new AuthenticationProviders(
                        true,
                        googleEnabled,
                        registrationEnabled
                ));
    }

    public record SessionResponse(
            UUID userId,
            String email,
            String displayName,
            boolean canCreateOrganization,
            List<OrganizationAccess> organizations
    ) {}

    public record OrganizationAccess(
            UUID id,
            String name,
            OrganizationRole role,
            List<OrganizationPermission> permissions
    ) {}

    public record CsrfResponse(
            String token,
            String headerName,
            String parameterName
    ) {}

    public record AuthenticationProviders(
            boolean nativeAuthentication,
            boolean google,
            boolean registrationEnabled
    ) {}
}