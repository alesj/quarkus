package io.quarkus.grpc.server.devmode;

import static io.restassured.RestAssured.when;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusDevModeTest;

public class GrpcWebClientDisabledDevModeTest {

    @RegisterExtension
    static final QuarkusDevModeTest test = new QuarkusDevModeTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addAsResource("web-client-disabled-dev-mode.properties", "application.properties"))
            .setCodeGenSources("proto");

    @Test
    void disabledClientIsNotGeneratedOrServed() {
        when().get("/grpc/index.js").then().statusCode(404);
        when().get("/grpc/browser.Browser.js").then().statusCode(404);
        when().get("/grpc/client.js").then().statusCode(404);
    }
}
