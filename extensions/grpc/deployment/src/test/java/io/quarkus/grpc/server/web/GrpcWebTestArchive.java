package io.quarkus.grpc.server.web;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;

import io.quarkus.grpc.web.test.HelloReply;
import io.quarkus.grpc.web.test.HelloReplyOrBuilder;
import io.quarkus.grpc.web.test.HelloRequest;
import io.quarkus.grpc.web.test.HelloRequestOrBuilder;
import io.quarkus.grpc.web.test.MutinyWebGreeterGrpc;
import io.quarkus.grpc.web.test.WebGreeterGrpc;
import io.quarkus.grpc.web.test.WebGreeterProto;

final class GrpcWebTestArchive {

    static final String BASE = "quarkus.grpc.server.grpc-health.enabled=false\n";

    private GrpcWebTestArchive() {
    }

    static JavaArchive archive(String properties) {
        return archive(WebGreeterService.class, properties);
    }

    static JavaArchive archive(Class<?> service, String properties) {
        return ShrinkWrap.create(JavaArchive.class)
                .addClasses(service, GrpcWebClient.class, WebGreeterGrpc.class, WebGreeterProto.class,
                        MutinyWebGreeterGrpc.class, HelloRequest.class, HelloReply.class,
                        HelloRequestOrBuilder.class, HelloReplyOrBuilder.class)
                .add(new StringAsset(BASE + properties), "application.properties");
    }
}
