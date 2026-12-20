package io.quarkus.grpc.server.web;

import io.grpc.stub.StreamObserver;
import io.quarkus.grpc.GrpcService;
import io.quarkus.grpc.web.test.HelloReply;
import io.quarkus.grpc.web.test.HelloRequest;
import io.quarkus.grpc.web.test.WebGreeterGrpc;
import io.quarkus.runtime.BlockingOperationControl;
import io.smallrye.common.annotation.Blocking;

/**
 * Replies with "Hello Neo" only when called off the event loop, so a gRPC-Web call proves the blocking dispatch ran.
 */
@GrpcService
@Blocking
public class BlockingWebGreeterService extends WebGreeterGrpc.WebGreeterImplBase {

    @Override
    public void sayHello(HelloRequest request, StreamObserver<HelloReply> responseObserver) {
        responseObserver.onNext(reply(prefix("Hello") + request.getName()));
        responseObserver.onCompleted();
    }

    @Override
    public void sayHelloStream(HelloRequest request, StreamObserver<HelloReply> responseObserver) {
        responseObserver.onNext(reply(prefix("Hello") + request.getName()));
        responseObserver.onNext(reply(prefix("Bye") + request.getName()));
        responseObserver.onCompleted();
    }

    private static String prefix(String greeting) {
        return BlockingOperationControl.isBlockingAllowed() ? greeting + " " : "event-loop ";
    }

    private static HelloReply reply(String message) {
        return HelloReply.newBuilder().setMessage(message).build();
    }
}
