package io.quarkus.grpc.server.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.http.HttpHeaders;

/**
 * A non-default {@code quarkus.http.root-path} mounts gRPC on the main router, which does not inherit the HTTP
 * router's CORS filter. The preflight is sent to the gRPC path, not under {@code /api}.
 */
public class GrpcWebCorsMainRouterTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> GrpcWebTestArchive.archive("""
                    quarkus.http.root-path=/api
                    quarkus.grpc.server.grpc-web=true
                    quarkus.http.cors.enabled=true
                    quarkus.http.cors.origins=http://localhost:3000
                    quarkus.http.cors.exposed-headers=grpc-status,grpc-message
                    """));

    @Test
    void preflightOnTheMainRouterExposesGrpcTrailers() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Exchange exchange = client.preflight("http://localhost:3000");
            assertThat(exchange.status()).isEqualTo(200);
            assertThat(exchange.headers().get(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                    .isEqualTo("http://localhost:3000");
            assertThat(exchange.headers().get(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS))
                    .contains("grpc-status")
                    .contains("grpc-message");
        }
    }
}
