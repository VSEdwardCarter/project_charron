package com.charron.api.travel.web;

import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(
        assignableTypes = TravelEstimationPolicyController.class
)
public class TravelEstimationPolicyExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleInvalidConfiguration(

            IllegalArgumentException exception

    ) {

        return problem(

                HttpStatus.BAD_REQUEST,

                "Invalid Travel Estimation Policy",

                exception.getMessage(),

                "INVALID_TRAVEL_ESTIMATION_POLICY"
        );
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleRevisionConflict() {

        ProblemDetail result = problem(

                HttpStatus.CONFLICT,

                "Travel Estimation Policy Revision Conflict",

                "The travel estimation policy has changed. "
                        + "Retrieve the current policy "
                        + "before saving another modification.",

                "TRAVEL_ESTIMATION_POLICY_REVISION_CHANGED"
        );

        result.setProperty(
                "retryable",
                false
        );

        result.setProperty(
                "refreshRequired",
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

        result.setProperty(
                "code",
                code
        );

        return result;
    }
}