package com.charron.api.security.identity.web;

import com.charron.api.security.identity.application.IndividualRegistrationService;
import com.charron.api.security.identity.application.IndividualRegistrationConflictException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/auth/register")
public class IndividualRegistrationController {

    private final IndividualRegistrationService registrationService;

    private final boolean registrationEnabled;

    public IndividualRegistrationController(
            IndividualRegistrationService registrationService,

            @Value("${charron.auth.registration-enabled:false}")
            boolean registrationEnabled
    ) {

        this.registrationService = registrationService;
        this.registrationEnabled = registrationEnabled;
    }

    @PostMapping(
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<IndividualRegistrationResponse> register(
            @RequestBody IndividualRegistrationRequest request
    ) {

        if (!registrationEnabled) {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND
            );
        }

        try {

            UUID userId = registrationService.register(
                    request.firstName(),
                    request.lastName(),
                    request.email(),
                    request.username(),
                    request.password(),
                    request.passwordConfirmation()
            );

            return ResponseEntity
                    .status(HttpStatus.CREATED)
                    .cacheControl(CacheControl.noStore())
                    .body(
                            new IndividualRegistrationResponse(
                                    userId
                            )
                    );

        } catch (IndividualRegistrationConflictException exception) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    exception.getMessage()
            );

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid registration information."
            );
        }
    }
}