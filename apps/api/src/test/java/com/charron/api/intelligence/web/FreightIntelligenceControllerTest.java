package com.charron.api.intelligence.web;

import com.charron.api.intelligence.application.FreightIntelligenceService;

import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.tenant.application.OperationalAuthorizationService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreightIntelligenceControllerTest {

    private FreightIntelligenceService service;

    private OperationalAuthorizationService authorization;

    private FreightIntelligenceController controller;

    @BeforeEach
    void setUp() {

        service = mock(
                FreightIntelligenceService.class
        );

        authorization = mock(
                OperationalAuthorizationService.class
        );

        controller = new FreightIntelligenceController(
                service,
                authorization
        );
    }

    @Test
    void organizationReadRequiresOperationalPermission() {

        UUID organizationId = UUID.randomUUID();

        byte[] content = "{}".getBytes(
                StandardCharsets.UTF_8
        );

        when(
                service.findResource("seasonal")
        ).thenReturn(
                Optional.of(content)
        );

        var response = controller.findResource(
                organizationId,
                null,
                "seasonal",
                null
        );

        var order = inOrder(
                authorization,
                service
        );

        order.verify(authorization)
                .requirePermission(
                        null,
                        organizationId,
                        null,
                        OrganizationPermission.READ_OPERATIONAL_DATA
                );

        order.verify(service)
                .findResource("seasonal");

        assertEquals(
                200,
                response.getStatusCode().value()
        );

        assertArrayEquals(
                content,
                response.getBody()
        );
    }

    @Test
    void sandboxReadRequiresOperationalPermission() {

        UUID sessionId = UUID.randomUUID();

        when(
                service.findResource("directional")
        ).thenReturn(
                Optional.of(new byte[0])
        );

        controller.findResource(
                null,
                sessionId,
                "directional",
                null
        );

        verify(authorization)
                .requirePermission(
                        null,
                        null,
                        sessionId,
                        OrganizationPermission.READ_OPERATIONAL_DATA
                );
    }

    @Test
    void deniedAuthorizationPreventsDataAccess() {

        UUID organizationId = UUID.randomUUID();

        when(
                authorization.requirePermission(
                        null,
                        organizationId,
                        null,
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        ).thenThrow(
                new AccessDeniedException("Denied")
        );

        assertThrows(
                AccessDeniedException.class,
                () -> controller.findResource(
                        organizationId,
                        null,
                        "seasonal",
                        null
                )
        );

        verifyNoInteractions(service);
    }

    @Test
    void unknownResourceReturnsNotFound() {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> controller.findResource(
                                UUID.randomUUID(),
                                null,
                                "unknown",
                                null
                        )
                );

        assertEquals(
                404,
                exception.getStatusCode().value()
        );

        verifyNoInteractions(service);
    }

    @Test
    void unavailablePublicationReturnsServiceUnavailable() {

        when(
                service.findResource("publication")
        ).thenReturn(
                Optional.empty()
        );

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> controller.findResource(
                                UUID.randomUUID(),
                                null,
                                "publication",
                                null
                        )
                );

        assertEquals(
                503,
                exception.getStatusCode().value()
        );
    }
}