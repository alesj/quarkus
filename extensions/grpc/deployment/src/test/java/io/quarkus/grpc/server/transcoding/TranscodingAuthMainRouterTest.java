package io.quarkus.grpc.server.transcoding;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * A non-default root path mounts gRPC on the main router. The security handlers copied onto that router, and its
 * failure handler, must treat transcoding paths as gRPC.
 */
public class TranscodingAuthMainRouterTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> TranscodingTestArchive.archive("""
                    quarkus.http.root-path=/api
                    """ + TranscodingAuthTest.PROPS));

    @Test
    void anonymousTranscodedCallOnTheMainRouterIsRejected() throws Exception {
        HttpResponse<String> response = TranscodingTestArchive.send("GET", "/v1/greet/Neo", null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(401);
    }

    @Test
    void authenticatedTranscodedCallOnTheMainRouterReachesTheService() throws Exception {
        HttpResponse<String> response = TranscodingTestArchive.send("GET", "/v1/greet/Neo", TranscodingAuthTest.JOHN);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.body()).contains("Hello Neo");
    }
}
