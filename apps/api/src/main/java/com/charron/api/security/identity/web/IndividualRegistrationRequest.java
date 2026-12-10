package com.charron.api.security.identity.web;

public record IndividualRegistrationRequest(

        String firstName,

        String lastName,

        String email,

        String username,

        String password,

        String passwordConfirmation

) {

    @Override
    public String toString() {

        return "IndividualRegistrationRequest[REDACTED]";
    }
}