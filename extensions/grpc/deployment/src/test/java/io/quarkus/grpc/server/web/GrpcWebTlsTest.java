package io.quarkus.grpc.server.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.certs.Format;
import io.smallrye.certs.junit5.Certificate;
import io.smallrye.certs.junit5.Certificates;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.net.PemTrustOptions;

/**
 * Browsers use HTTP/2 only over TLS. There gRPC-Web is not caught by the HTTP/1.x routing check, so only the
 * Vert.x protocol list decides whether it is served.
 */
@Certificates(baseDir = "target/certs", certificates = {
        @Certificate(name = "grpc-web", formats = { Format.PEM })
})
public class GrpcWebTlsTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> GrpcWebTestArchive.archive("""
                    quarkus.grpc.server.grpc-web=true
                    quarkus.http.ssl.certificate.files=target/certs/grpc-web.crt
                    quarkus.http.ssl.certificate.key-files=target/certs/grpc-web.key
                    quarkus.http.insecure-requests=disabled
                    """));

    @Test
    void unaryGrpcWebOverHttp2WithTls() throws Exception {
        GrpcWebClient.Result result = call(HttpVersion.HTTP_2, GrpcWebClient.GRPC_WEB, false);
        assertThat(result.version()).isEqualTo(HttpVersion.HTTP_2);
        assertThat(result.messages()).as(result.bodyPreview()).containsExactly("Hello Neo");
        assertThat(result.trailers()).contains("grpc-status:0");
    }

    @Test
    void serverStreamingGrpcWebOverHttp2WithTls() throws Exception {
        GrpcWebClient.Result result = call(HttpVersion.HTTP_2, GrpcWebClient.GRPC_WEB, true);
        assertThat(result.version()).isEqualTo(HttpVersion.HTTP_2);
        assertThat(result.messages()).as(result.bodyPreview()).containsExactly("Hello Neo", "Bye Neo");
        assertThat(result.trailers()).contains("grpc-status:0");
    }

    /**
     * Vert.x 5.2.4 installs the base64 deframer for {@code application/grpc-web-text} only when the request is not
     * HTTP/2 ({@code GrpcServerImpl.MethodCallHandler#createGrpcStream}). On HTTP/2 the base64 body is read as a binary
     * frame, its "length" overflows the max message size, and the call ends with {@code grpc-status: 8}.
     * Browsers use HTTP/2 over TLS, and grpc-web-text is the default mode of the grpc-web JavaScript client.
     */
    @Test
    @Disabled("Vert.x gRPC server does not base64-decode grpc-web-text requests on HTTP/2")
    void unaryGrpcWebTextOverHttp2WithTls() throws Exception {
        GrpcWebClient.Result result = call(HttpVersion.HTTP_2, GrpcWebClient.GRPC_WEB_TEXT, false);
        assertThat(result.version()).isEqualTo(HttpVersion.HTTP_2);
        assertThat(result.messages())
                .as("status=%s headers=%s body=%s", result.status(), result.headers(), result.bodyPreview())
                .containsExactly("Hello Neo");
        assertThat(result.trailers()).contains("grpc-status:0");
    }

    @Test
    void unaryGrpcWebTextOverHttp1WithTls() throws Exception {
        GrpcWebClient.Result result = call(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB_TEXT, false);
        assertThat(result.version()).isEqualTo(HttpVersion.HTTP_1_1);
        assertThat(result.messages()).as(result.bodyPreview()).containsExactly("Hello Neo");
        assertThat(result.trailers()).contains("grpc-status:0");
    }

    @Test
    void unaryGrpcWebOverHttp1WithTls() throws Exception {
        GrpcWebClient.Result result = call(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB, false);
        assertThat(result.version()).isEqualTo(HttpVersion.HTTP_1_1);
        assertThat(result.messages()).as(result.bodyPreview()).containsExactly("Hello Neo");
        assertThat(result.trailers()).contains("grpc-status:0");
    }

    private static GrpcWebClient.Result call(HttpVersion version, String contentType, boolean stream) throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8444, options -> options
                .setSsl(true)
                .setUseAlpn(true)
                .setTrustOptions(new PemTrustOptions().addCertPath("target/certs/grpc-web-ca.crt")))) {
            return stream ? client.serverStream(version, contentType) : client.unary(version, contentType);
        }
    }
}
