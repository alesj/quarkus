package io.quarkus.grpc.server.devmode;

import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.containsString;

import java.time.Duration;

import org.awaitility.Awaitility;
import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

public class GrpcWebClientDevModeTest {

    @RegisterExtension
    static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addAsResource("typescript-dev-mode.properties", "application.properties"))
            .setCodeGenSources("proto");

    @Test
    void protoChangeRegeneratesTheClient() {
        when().get("/grpc/index.js")
                .then()
                .statusCode(200)
                .body(containsString("export * as Browser from \"./browser.Browser.js\""));
        when().get("/grpc/browser.Browser.js")
                .then()
                .statusCode(200)
                .body(containsString("/v1/browser/"))
                .body(containsString("export async function hello"));
        when().get("/grpc/types.d.ts")
                .then()
                .statusCode(200)
                .body(containsString("export interface HelloRequest"));

        test.modifyFile("proto/browser.proto",
                text -> text.replace("/v1/browser/{name}", "/v2/browser/{name}"));

        Awaitility.await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> when().get("/grpc/browser.Browser.js")
                .then()
                .statusCode(200)
                .body(containsString("/v2/browser/")));
    }
}
