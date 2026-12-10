package com.charron.api.security.identity.infrastructure;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;

public final class IndividualRegistrationRateLimitFilter
        extends OncePerRequestFilter {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    IndividualRegistrationRateLimitFilter.class
            );

    private final IndividualRegistrationRateLimiter rateLimiter;

    public IndividualRegistrationRateLimitFilter(
            IndividualRegistrationRateLimiter rateLimiter
    ) {

        this.rateLimiter = Objects.requireNonNull(rateLimiter);
    }

    @Override
    protected boolean shouldNotFilter(
            HttpServletRequest request
    ) {

        return !"POST".equals(request.getMethod())
                || !(request.getContextPath() + "/api/auth/register")
                .equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String sourceIdentifier =
                request.getRemoteAddr();

        if (!rateLimiter.tryAcquire(sourceIdentifier)) {

            LOGGER.warn(
                    "category=SECURITY event=REGISTRATION_DENIED "
                            + "reason=RATE_LIMIT_EXCEEDED"
            );

            response.setStatus(429);

            response.setContentType("application/json");

            response.setHeader(
                    "Cache-Control",
                    "no-store"
            );

            response.getWriter().write("""
                    {
                        "message": "Too many registration requests. Please try again later."
                    }
                    """);

            return;
        }

        try {

            filterChain.doFilter(request, response);

        } finally {

            rateLimiter.release();
        }
    }
}