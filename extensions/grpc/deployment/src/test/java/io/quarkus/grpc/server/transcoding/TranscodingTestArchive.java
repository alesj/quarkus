package io.quarkus.grpc.server.transcoding;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;

import io.quarkus.grpc.transcoded.test.GreetReply;
import io.quarkus.grpc.transcoded.test.GreetReplyOrBuilder;
import io.quarkus.grpc.transcoded.test.GreetRequest;
import io.quarkus.grpc.transcoded.test.GreetRequestOrBuilder;
import io.quarkus.grpc.transcoded.test.MutinyTranscodedGreeterGrpc;
import io.quarkus.grpc.transcoded.test.TranscodedGreeter;
import io.quarkus.grpc.transcoded.test.TranscodedGreeterBean;
import io.quarkus.grpc.transcoded.test.TranscodedGreeterClient;
import io.quarkus.grpc.transcoded.test.TranscodedGreeterGrpc;
import io.quarkus.grpc.transcoded.test.TranscodedGreeterProto;

final class TranscodingTestArchive {

    static final String BASE = "quarkus.grpc.server.grpc-health.enabled=false\n";

    private TranscodingTestArchive() {
    }

    static JavaArchive archive(String properties) {
        return ShrinkWrap.create(JavaArchive.class)
                .addClasses(TranscodedGreeterService.class, TranscodingTestArchive.class,
                        TranscodedGreeter.class, TranscodedGreeterBean.class, TranscodedGreeterClient.class,
                        TranscodedGreeterGrpc.class, MutinyTranscodedGreeterGrpc.class, TranscodedGreeterProto.class,
                        GreetRequest.class, GreetReply.class, GreetRequestOrBuilder.class, GreetReplyOrBuilder.class)
                .add(new StringAsset(BASE + properties), "application.properties");
    }

    /**
     * Plain HTTP/1.1 call, the way a browser {@code fetch()} reaches a transcoded method. No {@code Content-Type}.
     */
    static HttpResponse<String> send(String method, String path, String authorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:8081" + path))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
