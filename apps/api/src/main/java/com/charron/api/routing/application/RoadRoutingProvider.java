package com.charron.api.routing.application;

import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;

public interface RoadRoutingProvider {

    RoadRoutingOutcome route(

            RoadRoutingRequest request

    );
}