package io.quarkus.grpc.runtime.config;

import java.util.Optional;
import java.util.OptionalInt;

import io.quarkus.runtime.annotations.ConfigGroup;
import io.smallrye.config.WithDefault;

@ConfigGroup
public interface GrpcServerConfiguration {

    /**
     * The max inbound message size in bytes.
     */
    OptionalInt maxInboundMessageSize();

    /**
     * Enables the gRPC Reflection Service.
     * By default, the reflection service is only exposed in {@code dev} mode.
     * This setting allows overriding this choice and enable the reflection service every time.
     */
    @WithDefault("false")
    boolean enableReflectionService();

    /**
     * gRPC compression, e.g. "gzip"
     */
    Optional<String> compression();

    /**
     * Allow gRPC-Web ({@code application/grpc-web} and {@code application/grpc-web-text}), including over HTTP/1.1.
     * <p>
     * When this is {@code false} (the default), those protocols are removed from the Vert.x gRPC server, so a browser
     * client is rejected on both HTTP/1.1 and HTTP/2. Plain {@code application/grpc} stays HTTP/2-only either way.
     * <p>
     * Cross-origin browser calls also need {@code quarkus.http.cors.*}. Expose {@code grpc-status} and
     * {@code grpc-message} via {@code quarkus.http.cors.exposed-headers}.
     */
    @WithDefault("false")
    boolean grpcWeb();

    /**
     * Expose gRPC methods that declare {@code google.api.http} as HTTP/JSON endpoints.
     * <p>
     * The proto annotation is the opt-in. This flag is a kill switch. When {@code false}, those paths are not
     * registered and are not treated as gRPC by the router.
     */
    @WithDefault("true")
    boolean transcoding();
}
