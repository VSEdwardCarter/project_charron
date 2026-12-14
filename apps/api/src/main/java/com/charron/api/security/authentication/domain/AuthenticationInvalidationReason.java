package com.charron.api.security.authentication.domain;

public enum AuthenticationInvalidationReason {

    LOGOUT,

    EXPIRED,

    ACCOUNT_REVOKED,

    AUTHENTICATION_REPLACED,

    ADMINISTRATIVE
}