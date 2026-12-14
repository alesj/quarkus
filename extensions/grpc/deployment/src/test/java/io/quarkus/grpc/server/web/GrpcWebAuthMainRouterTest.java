package io.quarkus.grpc.server.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.http.HttpVersion;

/**
 * Security handlers copied onto the main router must still see gRPC-Web once the flag is on.
 */
public class GrpcWebAuthMainRouterTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> GrpcWebTestArchive.archive("""
                    quarkus.http.root-path=/api
                    """ + GrpcWebAuthTest.PROPS));

    @Test
    void anonymousGrpcWebOnTheMainRouterIsRejected() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.unary(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB);
            assertThat(result.status()).isEqualTo(401);
        }
    }
}
