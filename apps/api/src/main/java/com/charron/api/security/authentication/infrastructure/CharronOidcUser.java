package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class CharronOidcUser
        extends DefaultOidcUser
        implements CharronPrincipal {

    private final UUID userId;

    public CharronOidcUser(
            UUID userId,
            OidcUser providerUser
    ) {

        super(
                List.of(
                        new SimpleGrantedAuthority(
                                "ROLE_AUTHENTICATED_USER"
                        )
                ),
                providerUser.getIdToken(),
                providerUser.getUserInfo()
        );

        this.userId = Objects.requireNonNull(
                userId,
                "CHARRON user ID is required"
        );
    }

    @Override
    public UUID getUserId() {

        return userId;
    }

    @Override
    public String getName() {

        return userId.toString();
    }

}