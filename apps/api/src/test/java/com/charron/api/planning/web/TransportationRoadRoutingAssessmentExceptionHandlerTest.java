package com.charron.api.planning.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TransportationRoadRoutingAssessmentExceptionHandlerTest {

    private final TransportationRoadRoutingAssessmentExceptionHandler
            handler =
            new TransportationRoadRoutingAssessmentExceptionHandler();

    @Test
    void mapsInvalidRequestToBadRequest() {

        var result = handler.handleInvalidRequest();

        assertEquals(400, result.getStatus());

        assertEquals(

                "INVALID_TRANSPORTATION_ROAD_ROUTING_REQUEST",

                result.getProperties().get("code")
        );
    }

    @Test
    void mapsUnavailableResourceToNotFound() {

        var result = handler.handleResourceNotFound();

        assertEquals(404, result.getStatus());

        assertEquals(

                "TRANSPORTATION_ROAD_ROUTING_RESOURCE_NOT_FOUND",

                result.getProperties().get("code")
        );
    }

    @Test
    void mapsDemandRevisionConflictToRefreshRequired() {

        var result = handler.handleDemandRevisionChanged();

        assertEquals(409, result.getStatus());

        assertEquals(

                "TRANSPORTATION_SHIPMENT_DEMAND_REVISION_CHANGED",

                result.getProperties().get("code")
        );

        assertEquals(

                Boolean.TRUE,

                result.getProperties().get("refreshRequired")
        );
    }

    @Test
    void mapsDisabledRoutingProviderToServiceUnavailable() {

        var result = handler.handleRoutingUnavailable();

        assertEquals(503, result.getStatus());

        assertEquals(

                "TRANSPORTATION_ROAD_ROUTING_UNAVAILABLE",

                result.getProperties().get("code")
        );

        assertFalse(
                result.getDetail().contains("Valhalla")
        );
    }
}