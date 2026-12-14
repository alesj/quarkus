package io.quarkus.grpc.transcoding;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.restassured.RestAssured;
import io.restassured.config.EncoderConfig;

/**
 * gRPC-Web and CORS against the packaged application. In this repository that runs only with {@code -Dnative}.
 */
@QuarkusIntegrationTest
public class GrpcWebIT {

    private static final String ORIGIN = "http://localhost:3000";
    private static final String METHOD = "/transcoding.TranscodingService/GetSimple";

    @Test
    void unaryGrpcWebReturnsTheItemId() {
        given()
                .config(RestAssured.config()
                        .encoderConfig(
                                EncoderConfig.encoderConfig().appendDefaultContentCharsetToContentTypeIfUndefined(false)))
                .contentType("application/grpc-web+proto")
                .header("x-grpc-web", "1")
                .body(frame("item-123"))
                .when().post(METHOD)
                .then()
                .statusCode(200)
                .body(containsString("item-123"));
    }

    @Test
    void preflightExposesGrpcTrailers() {
        given()
                .header("Origin", ORIGIN)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "content-type,x-grpc-web")
                .when().options(METHOD)
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", ORIGIN)
                .header("Access-Control-Expose-Headers", containsString("grpc-status"))
                .header("Access-Control-Expose-Headers", containsString("grpc-message"));
    }

    private static byte[] frame(String itemId) {
        byte[] text = itemId.getBytes(StandardCharsets.UTF_8);
        byte[] message = new byte[2 + text.length];
        message[0] = 0x0a;
        message[1] = (byte) text.length;
        System.arraycopy(text, 0, message, 2, text.length);
        byte[] frame = new byte[5 + message.length];
        frame[4] = (byte) message.length;
        System.arraycopy(message, 0, frame, 5, message.length);
        return frame;
    }
}
