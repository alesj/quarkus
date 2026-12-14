package io.quarkus.grpc.transcoding;

import io.quarkus.test.junit.QuarkusIntegrationTest;

/**
 * Runs {@link TranscodingTest} against the packaged application. The same class is what
 * {@code mvn verify -Dnative} executes as a native image.
 */
@QuarkusIntegrationTest
public class TranscodingIT extends TranscodingTest {
}
