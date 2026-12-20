package io.quarkus.grpc.server.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;

public class GrpcWebCorsTest {

    private static final String ORIGIN = "http://localhost:3000";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> GrpcWebTestArchive.archive("""
                    quarkus.grpc.server.grpc-web=true
                    quarkus.http.cors.enabled=true
                    quarkus.http.cors.origins=http://localhost:3000
                    quarkus.http.cors.exposed-headers=grpc-status,grpc-message
                    """));

    @Test
    void preflightExposesGrpcTrailers() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Exchange exchange = client.preflight(ORIGIN);
            assertThat(exchange.status()).isEqualTo(200);
            assertThat(exchange.headers().get(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo(ORIGIN);
            assertThat(exchange.headers().get(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS))
                    .contains("grpc-status")
                    .contains("grpc-message");
        }
    }

    @Test
    void actualResponseExposesGrpcTrailers() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            MultiMap headers = MultiMap.caseInsensitiveMultiMap().add(HttpHeaders.ORIGIN, ORIGIN);
            GrpcWebClient.Exchange exchange = client.exchange(HttpVersion.HTTP_1_1, HttpMethod.POST, GrpcWebClient.UNARY,
                    GrpcWebClient.GRPC_WEB, GrpcWebClient.grpcFrame(new byte[] { 0x0a, 0x03, 'N', 'e', 'o' }), headers);
            assertThat(exchange.status()).isEqualTo(200);
            assertThat(exchange.headers().get(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo(ORIGIN);
            assertThat(exchange.headers().get(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS))
                    .contains("grpc-status")
                    .contains("grpc-message");
        }
    }

}
