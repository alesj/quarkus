package io.quarkus.grpc.server.devmode;

import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.containsString;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

public class GrpcTypeScriptDevModeTest {

    @RegisterExtension
    static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addAsResource("typescript-dev-mode.properties", "application.properties"))
            .setCodeGenSources("proto");

    @Test
    void protoChangeRegeneratesTheClient() throws InterruptedException {
        when().get("/grpc/client.ts")
                .then()
                .statusCode(200)
                .body(containsString("/v1/browser/"));

        test.modifyFile("proto/browser.proto",
                text -> text.replace("/v1/browser/{name}", "/v2/browser/{name}"));
        Thread.sleep(5000);

        when().get("/grpc/client.ts")
                .then()
                .statusCode(200)
                .body(containsString("/v2/browser/"));
    }
}
