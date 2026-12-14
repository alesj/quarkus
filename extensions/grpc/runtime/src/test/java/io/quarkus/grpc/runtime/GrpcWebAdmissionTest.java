package io.quarkus.grpc.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.vertx.core.http.HttpVersion;

class GrpcWebAdmissionTest {

    @Test
    void http1GrpcWebIsRejectedWhenDisabled() {
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_1_1, "application/grpc-web+proto", false)).isFalse();
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_1_1, "application/grpc-web-text", false)).isFalse();
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_1_0, "application/grpc-web", false)).isFalse();
    }

    @Test
    void http1GrpcWebIsAdmittedWhenEnabled() {
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_1_1, "application/grpc-web+proto", true)).isTrue();
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_1_1, "application/grpc-web-text+proto", true)).isTrue();
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_1_1, "Application/GRPC-Web", true)).isTrue();
    }

    @Test
    void plainGrpcStaysHttp2Only() {
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_1_1, "application/grpc", true)).isFalse();
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_1_1, "application/grpc+proto", true)).isFalse();
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_2, "application/grpc", false)).isTrue();
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_2, "application/grpc+proto", true)).isTrue();
    }

    @Test
    void http2GrpcWebMatchesTheContentTypeBeforeTheProtocolSwitch() {
        // The Vert.x protocol switch, not this predicate, rejects HTTP/2 gRPC-Web when the flag is off.
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_2, "application/grpc-web+proto", false)).isTrue();
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_2, "application/grpc-web-text", true)).isTrue();
    }

    @Test
    void missingContentTypeIsNotGrpc() {
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_2, null, true)).isFalse();
        assertThat(GrpcServerRecorder.isGrpc(HttpVersion.HTTP_1_1, "  ", true)).isFalse();
    }
}
