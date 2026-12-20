package io.quarkus.grpc.server.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.http.HttpVersion;

/**
 * {@code @Blocking} is applied by grpc-java interceptors on the service definition. gRPC-Web goes through the same
 * bridge, so a browser call must also be dispatched to a worker thread.
 */
public class GrpcWebBlockingTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> GrpcWebTestArchive.archive(BlockingWebGreeterService.class,
                    "quarkus.grpc.server.grpc-web=true\n"));

    @Test
    void unaryGrpcWebRunsOnAWorkerThread() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.unary(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB);
            assertThat(result.messages()).as(result.bodyPreview()).containsExactly("Hello Neo");
            assertThat(result.trailers()).contains("grpc-status:0");
        }
    }

    @Test
    void serverStreamingGrpcWebTextRunsOnAWorkerThread() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.serverStream(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB_TEXT);
            assertThat(result.messages()).as(result.bodyPreview()).containsExactly("Hello Neo", "Bye Neo");
            assertThat(result.trailers()).contains("grpc-status:0");
        }
    }
}
