package io.quarkus.grpc.server.web;

import io.grpc.stub.StreamObserver;
import io.quarkus.grpc.GrpcService;
import io.quarkus.grpc.web.test.HelloReply;
import io.quarkus.grpc.web.test.HelloRequest;
import io.quarkus.grpc.web.test.WebGreeterGrpc;

@GrpcService
public class WebGreeterService extends WebGreeterGrpc.WebGreeterImplBase {

    @Override
    public void sayHello(HelloRequest request, StreamObserver<HelloReply> responseObserver) {
        responseObserver.onNext(reply("Hello " + request.getName()));
        responseObserver.onCompleted();
    }

    @Override
    public void sayHelloStream(HelloRequest request, StreamObserver<HelloReply> responseObserver) {
        responseObserver.onNext(reply("Hello " + request.getName()));
        responseObserver.onNext(reply("Bye " + request.getName()));
        responseObserver.onCompleted();
    }

    private static HelloReply reply(String message) {
        return HelloReply.newBuilder().setMessage(message).build();
    }
}
