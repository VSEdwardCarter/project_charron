package com.charron.api.security.authentication.infrastructure;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;

public final class NativeAuthenticationRateLimitFilter
        extends OncePerRequestFilter {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    NativeAuthenticationRateLimitFilter.class
            );

    private final NativeAuthenticationRateLimiter rateLimiter;

    public NativeAuthenticationRateLimitFilter(
            NativeAuthenticationRateLimiter rateLimiter
    ) {
        this.rateLimiter = Objects.requireNonNull(rateLimiter);
    }

    @Override
    protected boolean shouldNotFilter(
            HttpServletRequest request
    ) {

        return !"POST".equals(request.getMethod())
                || !(request.getContextPath() + "/login")
                .equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String accountIdentifier =
                request.getParameter("username");

        String sourceIdentifier =
                request.getRemoteAddr();

        if (!rateLimiter.tryAcquire(
                accountIdentifier,
                sourceIdentifier
        )) {

            LOGGER.warn(
                    "category=SECURITY event=LOGIN_DENIED "
                            + "provider=native reason=RATE_LIMIT_EXCEEDED"
            );

            response.sendRedirect(
                    request.getContextPath() + "/login?error"
            );

            return;
        }

        try {

            filterChain.doFilter(request, response);

        } finally {

            rateLimiter.release();
        }
    }
}