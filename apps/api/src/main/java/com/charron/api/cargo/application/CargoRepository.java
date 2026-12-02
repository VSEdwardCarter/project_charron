package com.charron.api.cargo.application;

import com.charron.api.cargo.domain.Cargo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CargoRepository {

    void insert(UUID organizationId, Cargo cargo);

    Optional<Cargo> findById(
            UUID organizationId,
            UUID cargoId
    );

    List<Cargo> findAll(UUID organizationId);
}