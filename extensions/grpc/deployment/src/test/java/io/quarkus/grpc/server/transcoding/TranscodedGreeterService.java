package io.quarkus.grpc.server.transcoding;

import io.quarkus.grpc.GrpcService;
import io.quarkus.grpc.transcoded.test.GreetReply;
import io.quarkus.grpc.transcoded.test.GreetRequest;
import io.quarkus.grpc.transcoded.test.TranscodedGreeter;
import io.smallrye.mutiny.Uni;

@GrpcService
public class TranscodedGreeterService implements TranscodedGreeter {

    @Override
    public Uni<GreetReply> greet(GreetRequest request) {
        return Uni.createFrom().item(reply("Hello " + request.getName()));
    }

    @Override
    public Uni<GreetReply> search(GreetRequest request) {
        return Uni.createFrom().item(reply("Found " + request.getName()));
    }

    private static GreetReply reply(String message) {
        return GreetReply.newBuilder().setMessage(message).build();
    }
}
