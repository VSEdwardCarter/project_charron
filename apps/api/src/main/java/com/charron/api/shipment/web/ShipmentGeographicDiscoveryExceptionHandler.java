package com.charron.api.shipment.web;

import com.charron.api.shipment.application.ShipmentGeographicDiscoveryLimitException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.NoSuchElementException;

@RestControllerAdvice(
        assignableTypes = ShipmentGeographicDiscoveryController.class
)
public class ShipmentGeographicDiscoveryExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleInvalidRequest(
            IllegalArgumentException exception
    ) {

        return problem(

                HttpStatus.BAD_REQUEST,

                "Invalid Geographic Discovery Request",

                exception.getMessage(),

                "INVALID_GEOGRAPHIC_DISCOVERY_REQUEST"
        );
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleReferenceNotFound() {

        return problem(

                HttpStatus.NOT_FOUND,

                "Pending Reference Shipment Not Found",

                "The requested pending reference shipment "
                        + "is unavailable.",

                "GEOGRAPHIC_DISCOVERY_REFERENCE_NOT_FOUND"
        );
    }

    @ExceptionHandler(ShipmentGeographicDiscoveryLimitException.class)
    public ProblemDetail handlePopulationLimit(
            ShipmentGeographicDiscoveryLimitException exception
    ) {

        ProblemDetail result = problem(

                HttpStatus.BAD_REQUEST,

                "Geographic Discovery Population Limit Exceeded",

                exception.getMessage(),

                "GEOGRAPHIC_DISCOVERY_POPULATION_LIMIT_EXCEEDED"
        );

        result.setProperty(
                "maximumCandidates",
                exception.maximumCandidates()
        );

        result.setProperty(
                "narrowerWindowRequired",
                true
        );

        return result;
    }

    private ProblemDetail problem(

            HttpStatus status,

            String title,

            String detail,

            String code

    ) {

        ProblemDetail result =
                ProblemDetail.forStatusAndDetail(
                        status,
                        detail
                );

        result.setTitle(title);

        result.setProperty("code", code);

        return result;
    }
}