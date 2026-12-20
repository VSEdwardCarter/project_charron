package com.charron.api.planning.web;

import com.charron.api.planning.application
        .TransportationRoadRoutingAssessmentService;

import org.springframework.dao.OptimisticLockingFailureException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import org.springframework.http.converter
        .HttpMessageNotReadableException;

import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.NoSuchElementException;

@RestControllerAdvice(

        assignableTypes =
                TransportationRoadRoutingAssessmentController.class

)
public class TransportationRoadRoutingAssessmentExceptionHandler {

    // ========================================================
    // Invalid request
    // ========================================================

    @ExceptionHandler({

            IllegalArgumentException.class,

            HttpMessageNotReadableException.class

    })
    public ProblemDetail handleInvalidRequest() {

        return problem(

                HttpStatus.BAD_REQUEST,

                "Invalid Road Routing Assessment Request",

                "The road routing assessment request contains "
                        + "missing or invalid planning parameters.",

                "INVALID_TRANSPORTATION_ROAD_ROUTING_REQUEST"
        );
    }

    // ========================================================
    // Organization-scoped resource availability
    // ========================================================

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleResourceNotFound() {

        return problem(

                HttpStatus.NOT_FOUND,

                "Road Routing Assessment Resource Not Found",

                "One or more requested shipments, equipment "
                        + "records or cargo spaces are unavailable.",

                "TRANSPORTATION_ROAD_ROUTING_RESOURCE_NOT_FOUND"
        );
    }

    // ========================================================
    // Shipment demand revision conflict
    // ========================================================

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleDemandRevisionChanged() {

        var result = problem(

                HttpStatus.CONFLICT,

                "Shipment Demand Revision Changed",

                "Shipment demand has changed. Refresh the "
                        + "transportation opportunity before "
                        + "requesting another road routing assessment.",

                "TRANSPORTATION_SHIPMENT_DEMAND_REVISION_CHANGED"
        );

        result.setProperty(

                "refreshRequired",

                true
        );

        return result;
    }

    // ========================================================
    // Optional routing provider unavailable
    // ========================================================

    @ExceptionHandler(
            TransportationRoadRoutingAssessmentService
                    .RoutingUnavailableException.class
    )
    public ProblemDetail handleRoutingUnavailable() {

        return problem(

                HttpStatus.SERVICE_UNAVAILABLE,

                "Road Routing Unavailable",

                "Road routing is currently unavailable. "
                        + "Existing preliminary transportation "
                        + "assessments remain available.",

                "TRANSPORTATION_ROAD_ROUTING_UNAVAILABLE"
        );
    }

    // ========================================================
    // Problem response construction
    // ========================================================

    private static ProblemDetail problem(

            HttpStatus status,

            String title,

            String detail,

            String code

    ) {

        var result = ProblemDetail.forStatusAndDetail(

                status,

                detail
        );

        result.setTitle(title);

        result.setProperty("code", code);

        return result;
    }
}