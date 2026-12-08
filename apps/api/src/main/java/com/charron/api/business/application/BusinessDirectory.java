package com.charron.api.business.application;

import com.charron.api.business.domain.BusinessReference;

import java.util.List;
import java.util.Optional;

public interface BusinessDirectory {

    Optional<BusinessReference> findByRegistration(
            String registrationType,
            String registrationValue
    );

    List<BusinessReference> searchByName(
            String businessName,
            String countryCode,
            String stateProvince
    );

}