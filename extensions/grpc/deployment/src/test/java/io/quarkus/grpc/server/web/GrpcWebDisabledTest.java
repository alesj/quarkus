package io.quarkus.grpc.server.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.http.HttpVersion;

public class GrpcWebDisabledTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> GrpcWebTestArchive.archive("quarkus.grpc.server.grpc-web=false\n"));

    @Test
    void http1GrpcWebIsNotRouted() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.unary(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB);
            assertThat(result.status()).isEqualTo(404);
        }
    }

    @Test
    void http2GrpcWebIsRejectedByTheServer() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.unary(HttpVersion.HTTP_2, GrpcWebClient.GRPC_WEB);
            assertThat(result.status()).isEqualTo(415);
        }
    }

    @Test
    void http2GrpcWebTextIsRejectedByTheServer() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.unary(HttpVersion.HTTP_2, GrpcWebClient.GRPC_WEB_TEXT);
            assertThat(result.status()).isEqualTo(415);
        }
    }

    @Test
    void webClientIsNotServedWhenDisabled() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Exchange javascript = client.exchange(io.vertx.core.http.HttpVersion.HTTP_1_1,
                    io.vertx.core.http.HttpMethod.GET, "/grpc/client.js", null, null, null);
            GrpcWebClient.Exchange declarations = client.exchange(io.vertx.core.http.HttpVersion.HTTP_1_1,
                    io.vertx.core.http.HttpMethod.GET, "/grpc/client.d.ts", null, null, null);
            assertThat(javascript.status()).isEqualTo(404);
            assertThat(declarations.status()).isEqualTo(404);
        }
    }

    @Test
    void plainGrpcOnHttp1IsNotRouted() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.unary(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC);
            assertThat(result.status()).isEqualTo(404);
        }
    }
}
