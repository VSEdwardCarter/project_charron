package com.charron.api.security.authentication.infrastructure;

import com.charron.api.security.authentication.domain.CharronPrincipal;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CharronNativePrincipalTest {

    private static final UUID USER_ID =
            UUID.randomUUID();

    @Test
    void exposesInternalUserId() {

        CharronNativePrincipal principal =
                new CharronNativePrincipal(USER_ID);

        assertEquals(
                USER_ID,
                principal.getUserId()
        );
    }

    @Test
    void usesInternalUserIdAsPrincipalName() {

        CharronNativePrincipal principal =
                new CharronNativePrincipal(USER_ID);

        assertEquals(
                USER_ID.toString(),
                principal.getName()
        );
    }

    @Test
    void implementsCommonCharronPrincipalContract() {

        CharronPrincipal principal =
                new CharronNativePrincipal(USER_ID);

        assertEquals(
                USER_ID,
                principal.getUserId()
        );
    }

    @Test
    void implementsJavaSecurityPrincipalContract() {

        Principal principal =
                new CharronNativePrincipal(USER_ID);

        assertEquals(
                USER_ID.toString(),
                principal.getName()
        );
    }

    @Test
    void rejectsMissingUserId() {

        assertThrows(
                NullPointerException.class,
                () -> new CharronNativePrincipal(null)
        );
    }

    @Test
    void principalsWithSameUserIdAreEqual() {

        CharronNativePrincipal first =
                new CharronNativePrincipal(USER_ID);

        CharronNativePrincipal second =
                new CharronNativePrincipal(USER_ID);

        assertEquals(first, second);

        assertEquals(
                first.hashCode(),
                second.hashCode()
        );
    }

    @Test
    void principalsWithDifferentUserIdsAreNotEqual() {

        CharronNativePrincipal first =
                new CharronNativePrincipal(USER_ID);

        CharronNativePrincipal second =
                new CharronNativePrincipal(
                        UUID.randomUUID()
                );

        assertNotEquals(first, second);
    }

}