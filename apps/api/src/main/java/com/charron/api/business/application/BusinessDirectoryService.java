package com.charron.api.business.application;

import com.charron.api.business.domain.BusinessReference;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class BusinessDirectoryService {

    private final List<BusinessDirectory> directories;

    public BusinessDirectoryService(
            List<BusinessDirectory> directories
    ) {

        this.directories = List.copyOf(directories);
    }

    public boolean isAvailable() {

        return !directories.isEmpty();
    }

    public Optional<BusinessReference> findByRegistration(
            String registrationType,
            String registrationValue
    ) {

        return directories.stream()
                .map(directory ->
                        directory.findByRegistration(
                                registrationType,
                                registrationValue
                        )
                )
                .flatMap(Optional::stream)
                .findFirst();
    }

    public List<BusinessReference> searchByName(
            String businessName,
            String countryCode,
            String stateProvince
    ) {

        return directories.stream()
                .flatMap(directory ->
                        directory.searchByName(
                                businessName,
                                countryCode,
                                stateProvince
                        ).stream()
                )
                .distinct()
                .limit(20)
                .toList();
    }

}