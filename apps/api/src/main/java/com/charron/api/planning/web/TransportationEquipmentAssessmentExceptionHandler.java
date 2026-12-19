package com.charron.api.planning.web;

import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.NoSuchElementException;

@RestControllerAdvice(
        assignableTypes =
                TransportationEquipmentAssessmentController.class
)
public class TransportationEquipmentAssessmentExceptionHandler {

    // ========================================================
    // Invalid assessment request
    // ========================================================

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleInvalidRequest(
            IllegalArgumentException exception
    ) {

        return problem(

                HttpStatus.BAD_REQUEST,

                "Invalid Equipment Assessment Request",

                "The equipment assessment request contains "
                        + "invalid planning parameters.",

                "INVALID_TRANSPORTATION_EQUIPMENT_ASSESSMENT_REQUEST"
        );
    }

    // ========================================================
    // Unavailable operational resources
    //
    // Do not identify resources belonging to another tenant.
    // ========================================================

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleResourceNotFound() {

        return problem(

                HttpStatus.NOT_FOUND,

                "Equipment Assessment Resource Not Found",

                "One or more requested shipments, equipment "
                        + "records or cargo spaces are unavailable.",

                "TRANSPORTATION_EQUIPMENT_ASSESSMENT_RESOURCE_NOT_FOUND"
        );
    }

    // ========================================================
    // Shipment demand revision conflict
    // ========================================================

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleDemandRevisionChanged() {

        ProblemDetail result = problem(

                HttpStatus.CONFLICT,

                "Shipment Demand Revision Changed",

                "Shipment demand has changed. Refresh the "
                        + "transportation opportunity before "
                        + "requesting another equipment assessment.",

                "TRANSPORTATION_SHIPMENT_DEMAND_REVISION_CHANGED"
        );

        result.setProperty(
                "refreshRequired",
                true
        );

        return result;
    }

    // ========================================================
    // Problem response construction
    // ========================================================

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