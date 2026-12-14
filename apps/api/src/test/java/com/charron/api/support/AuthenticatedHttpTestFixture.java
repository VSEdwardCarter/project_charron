package com.charron.api.support;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

public final class AuthenticatedHttpTestFixture {

    private final HttpClient client;
    private final int port;

    private boolean authenticated;

    public AuthenticatedHttpTestFixture(
            HttpClient client,
            int port
    ) {

        this.client = Objects.requireNonNull(client);

        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(
                    "Invalid test HTTP port"
            );
        }

        this.port = port;
    }

    public URI localUri(String path) {

        if (path == null || !path.startsWith("/")
                || path.startsWith("//")) {

            throw new IllegalArgumentException(
                    "Expected a local HTTP path"
            );
        }

        return URI.create(
                "http://127.0.0.1:" + port + path
        );
    }

    public String csrfToken() throws Exception {

        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(localUri("/login"))
                        .timeout(Duration.ofSeconds(5))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );

        assertEquals(
                200,
                response.statusCode(),
                response.body()
        );

        var inputs = Pattern.compile(
                "(?is)<input\\b[^>]*>"
        ).matcher(response.body());

        while (inputs.find()) {

            String input = inputs.group();

            if (Pattern.compile("\\bname=\"_csrf\"")
                    .matcher(input)
                    .find()) {

                var value = Pattern.compile(
                        "\\bvalue=\"([^\"]+)\""
                ).matcher(input);

                if (value.find()) {
                    return value.group(1);
                }
            }
        }

        throw new AssertionError(
                "Login form did not contain a CSRF token"
        );
    }

    public String authenticate(
            String email,
            String password
    ) throws Exception {

        if (authenticated) {

            throw new IllegalStateException(
                    "Test fixture is already authenticated"
            );
        }

        String form =
                "username=" + encode(email)
                        + "&password=" + encode(password)
                        + "&_csrf=" + encode(csrfToken());

        HttpResponse<String> response =
                submitForm("/login", form);

        assertEquals(
                200,
                response.statusCode(),
                response.body()
        );

        authenticated = true;

        assertEquals(
                "CHARRON authentication successful.",
                response.body()
        );

        // Authentication rotates the CSRF token.

        return csrfToken();
    }

    public void logout() throws Exception {

        if (!authenticated) {
            return;
        }

        HttpResponse<String> response =
                submitForm(
                        "/logout",
                        "_csrf=" + encode(csrfToken())
                );

        assertEquals(302, response.statusCode());

        assertTrue(
                response.headers()
                        .firstValue("Location")
                        .orElse("")
                        .endsWith("/login?logout")
        );

        authenticated = false;
    }

    public boolean isAuthenticated() {

        return authenticated;
    }

    private HttpResponse<String> submitForm(
            String path,
            String form
    ) throws Exception {

        return client.send(
                HttpRequest.newBuilder(localUri(path))
                        .timeout(Duration.ofSeconds(10))
                        .header(
                                "Content-Type",
                                "application/x-www-form-urlencoded"
                        )
                        .POST(
                                HttpRequest.BodyPublishers
                                        .ofString(form)
                        )
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private static String encode(String value) {

        return URLEncoder.encode(
                Objects.requireNonNull(value),
                StandardCharsets.UTF_8
        );
    }
}