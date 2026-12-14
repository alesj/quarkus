package io.quarkus.grpc.transcoding;

import io.quarkus.test.junit.QuarkusIntegrationTest;

/**
 * Runs {@link TypeScriptClientTest} against the packaged application, including the native image.
 */
@QuarkusIntegrationTest
public class TypeScriptClientIT extends TypeScriptClientTest {
}
