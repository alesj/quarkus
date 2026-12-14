package io.quarkus.grpc.transcoding;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
public class TypeScriptClientTest {

    @Test
    void clientIsServedAtTheDefaultPath() {
        given()
                .when().get("/grpc/client.ts")
                .then()
                .statusCode(200)
                .body(containsString("export async function getSinglePath"))
                .body(containsString("/v1/items/"))
                .body(containsString("export async function* watch"))
                .body(containsString("text/event-stream"))
                .body(not(containsString("function upload")));
    }
}
