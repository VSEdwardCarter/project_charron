package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CharronOidcUserTest {

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final String ISSUER =
            "https://accounts.google.com";

    private static final String SUBJECT =
            "google-subject-123456";

    private static final Instant ISSUED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private OidcIdToken idToken;

    private OidcUserInfo userInfo;

    private OidcUser providerUser;

    private CharronOidcUser principal;

    @BeforeEach
    void setUp() {

        idToken = new OidcIdToken(
                "test-id-token",
                ISSUED_AT,
                ISSUED_AT.plusSeconds(3600),
                Map.of(
                        "iss", ISSUER,
                        "sub", SUBJECT,
                        "email", "user@example.com",
                        "email_verified", true,
                        "hd", "example.com"
                )
        );

        userInfo = new OidcUserInfo(
                Map.of(
                        "sub", SUBJECT,
                        "name", "Test User"
                )
        );

        providerUser = new DefaultOidcUser(
                List.of(
                        new SimpleGrantedAuthority(
                                "OIDC_USER"
                        ),
                        new SimpleGrantedAuthority(
                                "SCOPE_email"
                        ),
                        new SimpleGrantedAuthority(
                                "ROLE_ADMIN"
                        )
                ),
                idToken,
                userInfo
        );

        principal = new CharronOidcUser(
                USER_ID,
                providerUser
        );
    }

    @Test
    void exposesInternalUserId() {

        assertEquals(
                USER_ID,
                principal.getUserId()
        );
    }

    @Test
    void usesInternalUserIdAsPrincipalName() {

        assertEquals(
                USER_ID.toString(),
                principal.getName()
        );
    }

    @Test
    void preservesProviderSubject() {

        assertEquals(
                SUBJECT,
                principal.getSubject()
        );
    }

    @Test
    void preservesProviderIssuer() {

        assertEquals(
                ISSUER,
                principal.getIssuer().toString()
        );
    }

    @Test
    void preservesProviderIdToken() {

        assertSame(
                idToken,
                principal.getIdToken()
        );
    }

    @Test
    void preservesProviderUserInfo() {

        assertSame(
                userInfo,
                principal.getUserInfo()
        );
    }

    @Test
    void preservesProviderClaims() {

        assertEquals(
                providerUser.getClaims(),
                principal.getClaims()
        );
    }

    @Test
    void preservesGoogleWorkspaceClaim() {

        assertEquals(
                "example.com",
                principal.getIdToken()
                        .getClaimAsString("hd")
        );
    }

    @Test
    void assignsOnlyCharronAuthenticationAuthority() {

        List<String> authorities =
                principal.getAuthorities()
                        .stream()
                        .map(GrantedAuthority::getAuthority)
                        .toList();

        assertEquals(
                List.of("ROLE_AUTHENTICATED_USER"),
                authorities
        );
    }

    @Test
    void doesNotInheritProviderAdministrativeAuthority() {

        assertFalse(
                principal.getAuthorities()
                        .stream()
                        .anyMatch(authority ->
                                authority.getAuthority()
                                        .equals("ROLE_ADMIN")
                        )
        );
    }

    @Test
    void supportsProviderWithoutUserInfo() {

        OidcUser providerWithoutUserInfo =
                new DefaultOidcUser(
                        List.of(
                                new SimpleGrantedAuthority(
                                        "OIDC_USER"
                                )
                        ),
                        idToken
                );

        CharronOidcUser principalWithoutUserInfo =
                new CharronOidcUser(
                        USER_ID,
                        providerWithoutUserInfo
                );

        assertNull(
                principalWithoutUserInfo.getUserInfo()
        );

        assertEquals(
                SUBJECT,
                principalWithoutUserInfo.getSubject()
        );
    }

    @Test
    void rejectsMissingInternalUserId() {

        assertThrows(
                NullPointerException.class,
                () -> new CharronOidcUser(
                        null,
                        providerUser
                )
        );
    }

    @Test
    void implementsCommonCharronPrincipalContract() {

        CharronPrincipal commonPrincipal = principal;

        assertEquals(
                USER_ID,
                commonPrincipal.getUserId()
        );
    }
}