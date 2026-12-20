package com.charron.api.commercial.infrastructure;

import com.charron.api.commercial.domain.CommercialShipmentSnapshot;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.util.Objects;

@Component
public class CommercialShipmentSnapshotCodec {

    private final JsonMapper jsonMapper;

    public CommercialShipmentSnapshotCodec(
            JsonMapper jsonMapper
    ) {

        this.jsonMapper = Objects.requireNonNull(
                jsonMapper,
                "JsonMapper is required"
        );
    }

    public String encode(
            CommercialShipmentSnapshot snapshot
    ) {

        Objects.requireNonNull(
                snapshot,
                "Commercial shipment snapshot is required"
        );

        return jsonMapper.writeValueAsString(snapshot);
    }

    public CommercialShipmentSnapshot decode(
            String json
    ) {

        if (json == null || json.isBlank()) {

            throw new IllegalArgumentException(
                    "Commercial shipment snapshot JSON is required"
            );
        }

        return Objects.requireNonNull(
                jsonMapper.readValue(
                        json,
                        CommercialShipmentSnapshot.class
                ),
                "Decoded commercial shipment snapshot is required"
        );
    }
}