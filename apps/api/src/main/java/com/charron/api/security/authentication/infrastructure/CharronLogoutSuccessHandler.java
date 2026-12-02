package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;

@Component
public class CharronLogoutSuccessHandler
        implements LogoutSuccessHandler {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    CharronLogoutSuccessHandler.class
            );

    @Override
    public void onLogoutSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication
    ) throws IOException, ServletException {

        if (authentication != null
                && authentication.getPrincipal()
                instanceof CharronPrincipal principal) {

            String provider =
                    resolveProvider(authentication);

            LOGGER.info(
                    "category=SECURITY event=LOGOUT_SUCCESS "
                            + "provider={} userId={} loggedOutAt={}",
                    provider,
                    principal.getUserId(),
                    Instant.now()
            );
        }

        response.sendRedirect(
                request.getContextPath()
                        + "/login?logout"
        );
    }

    private String resolveProvider(
            Authentication authentication
    ) {

        if (authentication instanceof
                OAuth2AuthenticationToken oauthAuthentication) {

            return oauthAuthentication
                    .getAuthorizedClientRegistrationId();
        }

        if (authentication instanceof
                UsernamePasswordAuthenticationToken) {

            return "native";
        }

        return "unknown";
    }

}