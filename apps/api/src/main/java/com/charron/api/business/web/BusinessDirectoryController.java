package com.charron.api.business.web;

import com.charron.api.business.application.BusinessDirectoryService;
import com.charron.api.business.domain.BusinessReference;
import com.charron.api.security.authentication.domain.CharronPrincipal;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/business/directory")
public class BusinessDirectoryController {

    private final BusinessDirectoryService directoryService;

    public BusinessDirectoryController(
            BusinessDirectoryService directoryService
    ) {

        this.directoryService = directoryService;
    }

    @GetMapping("/availability")
    public DirectoryAvailability availability(
            @AuthenticationPrincipal CharronPrincipal principal
    ) {

        requireAuthenticated(principal);

        return new DirectoryAvailability(
                directoryService.isAvailable()
        );
    }

    @GetMapping("/registration")
    public BusinessReference findByRegistration(
            @AuthenticationPrincipal CharronPrincipal principal,
            @RequestParam("registrationType")
            String registrationType,
            @RequestParam("registrationValue")
            String registrationValue
    ) {

        requireAuthenticated(principal);
        requireAvailable();

        try {

            return directoryService.findByRegistration(
                    registrationType,
                    registrationValue
            ).orElseThrow(() ->
                    new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Business registration not found"
                    )
            );

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage()
            );

        } catch (DataAccessException exception) {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Business directory is temporarily unavailable",
                    exception
            );
        }
    }

    @GetMapping("/search")
    public List<BusinessReference> searchByName(
            @AuthenticationPrincipal CharronPrincipal principal,
            @RequestParam("businessName")
            String businessName,
            @RequestParam(
                    name = "countryCode",
                    required = false
            )
            String countryCode,
            @RequestParam(
                    name = "stateProvince",
                    required = false
            )
            String stateProvince
    ) {

        requireAuthenticated(principal);
        requireAvailable();

        try {

            return directoryService.searchByName(
                    businessName,
                    countryCode,
                    stateProvince
            );

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage()
            );

        } catch (DataAccessException exception) {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Business directory is temporarily unavailable",
                    exception
            );
        }
    }

    private void requireAuthenticated(
            CharronPrincipal principal
    ) {

        if (principal == null || principal.getUserId() == null) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED
            );
        }
    }

    private void requireAvailable() {

        if (!directoryService.isAvailable()) {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Business directory is not enabled"
            );
        }
    }

    public record DirectoryAvailability(
            boolean available
    ) {}

}