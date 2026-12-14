package io.quarkus.grpc.server.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.quarkus.grpc.web.test.HelloReply;
import io.quarkus.grpc.web.test.HelloRequest;
import io.quarkus.grpc.web.test.WebGreeterGrpc;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.http.HttpVersion;

public class GrpcWebEnabledTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> GrpcWebTestArchive.archive("quarkus.grpc.server.grpc-web=true\n"));

    @Test
    void unaryGrpcWebOverHttp1() throws Exception {
        assertUnary(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB);
    }

    @Test
    void unaryGrpcWebTextOverHttp1() throws Exception {
        assertUnary(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB_TEXT);
    }

    @Test
    void serverStreamingGrpcWebOverHttp1() throws Exception {
        assertStream(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB);
    }

    @Test
    void serverStreamingGrpcWebTextOverHttp1() throws Exception {
        assertStream(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB_TEXT);
    }

    @Test
    void plainGrpcOnHttp1IsStillRejected() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.unary(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC);
            assertThat(result.status()).isEqualTo(404);
        }
    }

    @Test
    void nativeGrpcOverHttp2StillWorks() {
        ManagedChannel channel = ManagedChannelBuilder.forAddress("localhost", 8081).usePlaintext().build();
        try {
            HelloReply reply = WebGreeterGrpc.newBlockingStub(channel)
                    .sayHello(HelloRequest.newBuilder().setName("Neo").build());
            assertThat(reply.getMessage()).isEqualTo("Hello Neo");
        } finally {
            channel.shutdownNow();
        }
    }

    private static void assertUnary(HttpVersion version, String contentType) throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.unary(version, contentType);
            assertThat(result.messages())
                    .as("status=%s headers=%s body=%s trailers=%s", result.status(), result.headers(), result.bodyPreview(),
                            result.trailers())
                    .containsExactly("Hello Neo");
            assertThat(result.trailers()).contains("grpc-status:0");
        }
    }

    private static void assertStream(HttpVersion version, String contentType) throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.serverStream(version, contentType);
            assertThat(result.messages())
                    .as("status=%s headers=%s body=%s trailers=%s", result.status(), result.headers(), result.bodyPreview(),
                            result.trailers())
                    .containsExactly("Hello Neo", "Bye Neo");
            assertThat(result.trailers()).contains("grpc-status:0");
        }
    }
}
