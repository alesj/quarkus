package io.quarkus.grpc.transcoding;

import static io.restassured.RestAssured.given;

import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(TranscodingDisabledTest.DisableTranscoding.class)
public class TranscodingDisabledTest {

    public static class DisableTranscoding implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.grpc.server.transcoding", "false");
        }
    }

    @Test
    void annotatedPathIsNotServedWhenTranscodingIsOff() {
        given()
                .contentType("application/json")
                .when().get("/v1/items/item-123")
                .then()
                .statusCode(404);
    }
}
