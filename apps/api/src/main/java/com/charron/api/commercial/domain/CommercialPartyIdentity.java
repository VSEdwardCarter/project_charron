package com.charron.api.commercial.domain;

public record CommercialPartyIdentity(

        String companyName,

        String countryCode,

        String mcNumber,
        String dotNumber,

        String contactName,
        String contactEmail,
        String contactPhone,

        String billingAddress

) {

    public CommercialPartyIdentity {

        companyName = CommercialText.required(
                companyName,
                "Company name",
                250
        );

        countryCode = CommercialText.countryCode(
                countryCode
        );

        mcNumber = CommercialText.registrationNumber(
                mcNumber,
                "MC number"
        );

        dotNumber = CommercialText.registrationNumber(
                dotNumber,
                "DOT number"
        );

        contactName = CommercialText.optional(
                contactName,
                "Contact name",
                200
        );

        contactEmail = CommercialText.optional(
                contactEmail,
                "Contact email",
                320
        );

        contactPhone = CommercialText.optional(
                contactPhone,
                "Contact phone",
                80
        );

        billingAddress = CommercialText.optional(
                billingAddress,
                "Billing address",
                1000
        );
    }
}