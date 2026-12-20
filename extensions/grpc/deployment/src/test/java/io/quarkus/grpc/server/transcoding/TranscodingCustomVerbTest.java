package io.quarkus.grpc.server.transcoding;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

/**
 * {@code google.api.http} {@code custom} rules use a non-standard HTTP method.
 */
public class TranscodingCustomVerbTest {

    @RegisterExtension
    static final QuarkusExtensionTest config = new QuarkusExtensionTest()
            .setFlatClassPath(true)
            .setArchiveProducer(() -> TranscodingTestArchive.archive(""));

    @Test
    void customVerbReachesTheService() throws Exception {
        HttpResponse<String> response = TranscodingTestArchive.send("SEARCH", "/v1/greet-search/Neo", null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.body()).contains("Found Neo");
    }

    @Test
    void standardVerbOnACustomRuleIsNotServed() throws Exception {
        HttpResponse<String> response = TranscodingTestArchive.send("GET", "/v1/greet-search/Neo", null);
        assertThat(response.statusCode()).as(response.body()).isNotEqualTo(200);
        assertThat(response.body()).doesNotContain("Found Neo");
    }

    @Test
    void standardVerbRuleStillWorksNextToACustomOne() throws Exception {
        HttpResponse<String> response = TranscodingTestArchive.send("GET", "/v1/greet/Neo", null);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.body()).contains("Hello Neo");
    }
}
