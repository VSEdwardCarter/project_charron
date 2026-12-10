package com.charron.api.security.config;

import com.charron.api.security.authentication.infrastructure.ActiveAccountFilter;
import com.charron.api.security.authentication.infrastructure.CharronAuthenticationFailureHandler;
import com.charron.api.security.authentication.infrastructure.CharronAuthenticationSuccessHandler;
import com.charron.api.security.authentication.infrastructure.CharronLogoutSuccessHandler;
import com.charron.api.security.authentication.infrastructure.CharronOidcUserService;
import com.charron.api.security.authentication.infrastructure.NativeAuthenticationRateLimiter;
import com.charron.api.security.authentication.infrastructure.NativeAuthenticationRateLimitFilter;
import com.charron.api.security.identity.application.UserRepository;
import com.charron.api.security.identity.infrastructure.IndividualRegistrationRateLimiter;
import com.charron.api.security.identity.infrastructure.IndividualRegistrationRateLimitFilter;
import com.charron.api.security.organization.application.OrganizationAuthorizationService;
import com.charron.api.security.tenant.infrastructure.TenantContextFilter;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String[] DOCUMENTATION_ENDPOINTS = {
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs",
            "/v3/api-docs/**",
            "/v3/api-docs.yaml"
    };

    @Bean
    @Order(1)
    @Profile("dev & !test & !prod & !beta")
    public SecurityFilterChain developmentDocumentationFilterChain(
            HttpSecurity http
    ) throws Exception {

        http
                .securityMatcher(DOCUMENTATION_ENDPOINTS)

                .authorizeHttpRequests(authorize -> authorize
                        .anyRequest().permitAll()
                );

        return http.build();
    }

    @Bean
    @Order(2)
    @Profile("!test | security-test")
    public SecurityFilterChain applicationSecurityFilterChain(
            HttpSecurity http,
            UserRepository userRepository,
            Environment environment,
            NativeAuthenticationRateLimiter rateLimiter,
            IndividualRegistrationRateLimiter registrationRateLimiter,
            CharronOidcUserService oidcUserService,
            CharronAuthenticationSuccessHandler successHandler,
            CharronAuthenticationFailureHandler failureHandler,
            CharronLogoutSuccessHandler logoutSuccessHandler,
            OrganizationAuthorizationService organizationAuthorizationService,

            @Value("${charron.auth.registration-enabled:false}")
            boolean registrationEnabled

    ) throws Exception {

        boolean googleEnabled =
                environment.acceptsProfiles(
                        Profiles.of("google")
                );

        http
                .authorizeHttpRequests(authorize -> {

                    authorize
                            .dispatcherTypeMatchers(DispatcherType.ERROR)
                            .permitAll();

                    authorize
                            .requestMatchers("/login")
                            .permitAll();

                    if (googleEnabled) {

                        authorize
                                .requestMatchers(
                                        "/oauth2/authorization/google",
                                        "/login/oauth2/code/google"
                                )
                                .permitAll();
                    }

                    authorize
                            .requestMatchers(
                                    HttpMethod.GET,
                                    "/api/auth/csrf",
                                    "/api/auth/providers"
                            )
                            .permitAll();

                    // ==========================================
                    // Individual account registration
                    // ==========================================

                    if (registrationEnabled) {

                        authorize
                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/auth/register"
                                )
                                .permitAll();

                    } else {

                        authorize
                                .requestMatchers(
                                        "/api/auth/register"
                                )
                                .denyAll();
                    }

                    authorize
                            .requestMatchers(
                                    HttpMethod.GET,
                                    "/api/auth/session"
                            )
                            .authenticated();

                    authorize
                            .requestMatchers(
                                    HttpMethod.GET,
                                    "/api/business/directory/availability",
                                    "/api/business/directory/registration",
                                    "/api/business/directory/search"
                            )
                            .authenticated();

                    authorize
                            .requestMatchers(
                                    HttpMethod.POST,
                                    "/api/business/onboarding"
                            )
                            .authenticated();

                    authorize
                            .requestMatchers("/api/organizations/*/**")
                            .authenticated();

                    authorize.anyRequest().denyAll();
                })

                .exceptionHandling(exceptions -> exceptions
                        .defaultAuthenticationEntryPointFor(
                                new HttpStatusEntryPoint(
                                        HttpStatus.UNAUTHORIZED
                                ),
                                AnyRequestMatcher.INSTANCE
                        )
                )

                .formLogin(form -> form

                        .loginProcessingUrl("/login")

                        .usernameParameter("username")

                        .passwordParameter("password")

                        .successHandler(successHandler)

                        .failureHandler(failureHandler)

                        .permitAll()
                )

                .logout(logout -> logout

                        .invalidateHttpSession(true)

                        .clearAuthentication(true)

                        .deleteCookies("JSESSIONID")

                        .logoutSuccessHandler(
                                logoutSuccessHandler
                        )

                        .permitAll()
                );

        if (googleEnabled) {

            http.oauth2Login(oauth2 -> oauth2

                    .userInfoEndpoint(userInfo -> userInfo
                            .oidcUserService(oidcUserService)
                    )

                    .successHandler(successHandler)

                    .failureHandler(failureHandler)
            );
        }

        // ==========================================
        // Native authentication rate limiting
        // ==========================================

        http.addFilterBefore(
                new NativeAuthenticationRateLimitFilter(rateLimiter),
                UsernamePasswordAuthenticationFilter.class
        );

        // ==========================================
        // Individual registration rate limiting
        // ==========================================

        http.addFilterAfter(
                new IndividualRegistrationRateLimitFilter(
                        registrationRateLimiter
                ),
                AuthorizationFilter.class
        );

        // ==========================================
        // Active account enforcement
        // ==========================================

        http.addFilterBefore(
                new ActiveAccountFilter(userRepository),
                AuthorizationFilter.class
        );

        // ==========================================
        // Organizational tenant context
        // ==========================================

        http.addFilterAfter(
                new TenantContextFilter(
                        organizationAuthorizationService
                ),
                AuthorizationFilter.class
        );

        return http.build();
    }

    @Bean
    @Order(2)
    @Profile("test & !security-test")
    public SecurityFilterChain testSecurityFilterChain(
            HttpSecurity http
    ) throws Exception {

        http.authorizeHttpRequests(authorize -> authorize
                .anyRequest().denyAll()
        );

        return http.build();
    }
}