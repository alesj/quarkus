package io.quarkus.grpc.server.transcoding;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * A transcoded method is plain HTTP, so an HTTP permission must gate it like any other endpoint.
 */
public class TranscodingAuthTest {

    static final String PROPS = """
            quarkus.http.auth.basic=true
            quarkus.http.auth.proactive=true
            quarkus.http.auth.permission.greet.paths=/v1/greet/*
            quarkus.http.auth.permission.greet.policy=authenticated
            quarkus.security.users.embedded.enabled=true
            quarkus.security.users.embedded.plain-text=true
            quarkus.security.users.embedded.users.john=john
            quarkus.security.users.embedded.roles.john=user
            """;

    /** john:john */
    static final String JOHN = "Basic am9objpqb2hu";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> TranscodingTestArchive.archive(PROPS));

    @Test
    void anonymousTranscodedCallIsRejected() throws Exception {
        HttpResponse<String> response = TranscodingTestArchive.send("GET", "/v1/greet/Neo", null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(401);
    }

    @Test
    void wrongCredentialsAreRejected() throws Exception {
        // john:wrong
        HttpResponse<String> response = TranscodingTestArchive.send("GET", "/v1/greet/Neo", "Basic am9objp3cm9uZw==");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(401);
    }

    @Test
    void authenticatedTranscodedCallReachesTheService() throws Exception {
        HttpResponse<String> response = TranscodingTestArchive.send("GET", "/v1/greet/Neo", JOHN);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.body()).contains("\"message\"").contains("Hello Neo");
    }
}
