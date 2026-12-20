package io.quarkus.grpc.server.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpVersion;

public class GrpcWebAuthTest {

    static final String PROPS = """
            quarkus.grpc.server.grpc-web=true
            quarkus.http.auth.basic=true
            quarkus.http.auth.proactive=true
            quarkus.http.auth.permission.grpcweb.paths=/grpcweb.WebGreeter/*
            quarkus.http.auth.permission.grpcweb.policy=authenticated
            quarkus.security.users.embedded.enabled=true
            quarkus.security.users.embedded.plain-text=true
            quarkus.security.users.embedded.users.john=john
            quarkus.security.users.embedded.roles.john=user
            """;

    /** john:john */
    static final String JOHN = "Basic am9objpqb2hu";

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> GrpcWebTestArchive.archive(PROPS));

    @Test
    void anonymousGrpcWebIsRejected() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            GrpcWebClient.Result result = client.unary(HttpVersion.HTTP_1_1, GrpcWebClient.GRPC_WEB);
            assertThat(result.status()).isEqualTo(401);
        }
    }

    @Test
    void authenticatedGrpcWebReachesTheService() throws Exception {
        try (GrpcWebClient client = new GrpcWebClient(8081)) {
            MultiMap headers = MultiMap.caseInsensitiveMultiMap().add("Authorization", JOHN);
            GrpcWebClient.Result result = client.call(HttpVersion.HTTP_1_1, GrpcWebClient.UNARY, GrpcWebClient.GRPC_WEB,
                    headers);
            assertThat(result.status()).isEqualTo(200);
            assertThat(result.messages()).containsExactly("Hello Neo");
        }
    }
}
