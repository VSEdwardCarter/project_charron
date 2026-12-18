package com.charron.api.shipment.web;

import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(
        assignableTypes = GeographicCompatibilityPolicyController.class
)
public class GeographicCompatibilityPolicyExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleInvalidRequest(
            IllegalArgumentException exception
    ) {

        return problem(
                HttpStatus.BAD_REQUEST,
                "Invalid Geographic Compatibility Policy",
                exception.getMessage(),
                "INVALID_GEOGRAPHIC_COMPATIBILITY_POLICY"
        );
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleRevisionConflict() {

        ProblemDetail result = problem(

                HttpStatus.CONFLICT,

                "Geographic Compatibility Policy Revision Conflict",

                "The geographic compatibility policy has changed. "
                        + "Retrieve the current policy before "
                        + "submitting another modification.",

                "GEOGRAPHIC_COMPATIBILITY_POLICY_REVISION_CHANGED"
        );

        result.setProperty("retryable", false);

        result.setProperty("refreshRequired", true);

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