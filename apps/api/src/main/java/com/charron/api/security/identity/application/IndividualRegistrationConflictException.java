package com.charron.api.security.identity.application;

public class IndividualRegistrationConflictException
        extends RuntimeException {

    public IndividualRegistrationConflictException() {

        super(
                "Unable to register with the supplied account information."
        );
    }
}