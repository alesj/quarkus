package io.quarkus.grpc.codegen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import org.jboss.logmanager.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.grpc.codegen.WebClientPublisher.Locations;
import io.quarkus.grpc.codegen.WebClientPublisher.WriteResult;

class WebClientPublisherTest {

    private static final String JAVASCRIPT = WebClientPublisher.GENERATED_HEADER + "\nexport async function getItem() {}\n";
    private static final String DECLARATIONS = WebClientPublisher.GENERATED_HEADER
            + "\nexport function getItem(): Promise<void>;\n";
    private static final FileTime FIXED_TIME = FileTime.fromMillis(1_700_000_000_000L);

    @TempDir
    Path temp;

    @Test
    void writesClasspathAndOutputDirCopiesWithTheHeader() throws Exception {
        Path classes = temp.resolve("classes");
        Path project = temp.resolve("project");
        Path output = project.resolve("src/generated");

        WebClientPublisher.publish(JAVASCRIPT, DECLARATIONS,
                new Locations(classes, List.of(), project, "/grpc/", "src/generated"));

        Path served = classes.resolve("META-INF/resources/grpc/client.js");
        Path servedTypes = classes.resolve("META-INF/resources/grpc/client.d.ts");
        assertThat(served).isRegularFile();
        assertThat(servedTypes).isRegularFile();
        assertThat(Files.readString(served)).isEqualTo(JAVASCRIPT).startsWith(WebClientPublisher.GENERATED_HEADER);
        assertThat(Files.readString(servedTypes)).isEqualTo(DECLARATIONS);
        assertThat(Files.readString(output.resolve("client.js"))).isEqualTo(JAVASCRIPT);
        assertThat(Files.readString(output.resolve("client.d.ts"))).isEqualTo(DECLARATIONS);
    }

    @Test
    void unchangedContentIsNotRewritten() throws Exception {
        Path classes = temp.resolve("classes");
        Locations locations = new Locations(classes, List.of(), temp, "/api/grpc", null);
        WebClientPublisher.publish(JAVASCRIPT, DECLARATIONS, locations);

        Path served = classes.resolve("META-INF/resources/api/grpc/client.js");
        Files.setLastModifiedTime(served, FIXED_TIME);
        Files.setLastModifiedTime(classes.resolve("META-INF/resources/api/grpc/client.d.ts"), FIXED_TIME);

        assertThat(WebClientPublisher.writeGenerated(served, JAVASCRIPT)).isEqualTo(WriteResult.UNCHANGED);
        WebClientPublisher.publish(JAVASCRIPT, DECLARATIONS, locations);

        assertThat(Files.getLastModifiedTime(served)).isEqualTo(FIXED_TIME);
        assertThat(Files.getLastModifiedTime(classes.resolve("META-INF/resources/api/grpc/client.d.ts")))
                .isEqualTo(FIXED_TIME);
    }

    @Test
    void fileWithoutHeaderIsNotOverwritten() throws Exception {
        Path classes = temp.resolve("classes");
        Path project = temp.resolve("project");
        Path foreign = project.resolve("src/web/client.js");
        Files.createDirectories(foreign.getParent());
        Files.writeString(foreign, "export const mine = true;\n");
        Files.setLastModifiedTime(foreign, FIXED_TIME);
        Files.writeString(project.resolve("src/web/client.d.ts"), "export const mine: boolean;\n");

        Logger logger = Logger.getLogger(WebClientPublisher.class.getName());
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    warnings.add(format(record));
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        handler.setLevel(Level.ALL);
        logger.addHandler(handler);
        try {
            WebClientPublisher.publish(JAVASCRIPT, DECLARATIONS,
                    new Locations(classes, List.of(), project, "/grpc/", "src/web"));
        } finally {
            logger.removeHandler(handler);
        }

        assertThat(Files.readString(foreign)).isEqualTo("export const mine = true;\n");
        assertThat(Files.getLastModifiedTime(foreign)).isEqualTo(FIXED_TIME);
        assertThat(Files.readString(project.resolve("src/web/client.d.ts")))
                .doesNotContain(WebClientPublisher.GENERATED_HEADER);
        assertThat(Files.readString(classes.resolve("META-INF/resources/grpc/client.js"))).isEqualTo(JAVASCRIPT);
        assertThat(warnings).anyMatch(message -> message.contains(foreign.toString()))
                .anyMatch(message -> message.contains("does not contain the Quarkus gRPC generated-file header"));
    }

    @Test
    void userResourceWinsAndAPreviousGeneratedCopyIsRemoved() throws Exception {
        Path classes = temp.resolve("classes");
        Path source = temp.resolve("src/main/resources");
        Path user = source.resolve("META-INF/resources/grpc/client.js");
        Files.createDirectories(user.getParent());
        Files.writeString(user, "export const fromSource = true;\n");

        Path generated = classes.resolve("META-INF/resources/grpc/client.js");
        Files.createDirectories(generated.getParent());
        Files.writeString(generated, JAVASCRIPT);
        Files.writeString(classes.resolve("META-INF/resources/grpc/client.d.ts"), DECLARATIONS);

        WebClientPublisher.publish(JAVASCRIPT, DECLARATIONS,
                new Locations(classes, List.of(source), temp, "/grpc/", null));

        assertThat(generated).doesNotExist();
        assertThat(classes.resolve("META-INF/resources/grpc/client.d.ts")).doesNotExist();
        assertThat(Files.readString(user)).isEqualTo("export const fromSource = true;\n");
    }

    @Test
    void disablingRemovesGeneratedClasspathFilesOnly() throws Exception {
        Path classes = temp.resolve("classes");
        Path js = classes.resolve("META-INF/resources/grpc/client.js");
        Path dts = classes.resolve("META-INF/resources/grpc/client.d.ts");
        Path foreign = classes.resolve("META-INF/resources/grpc/notes.txt");
        Files.createDirectories(js.getParent());
        Files.writeString(js, JAVASCRIPT);
        Files.writeString(dts, "export const mine: boolean;\n");
        Files.writeString(foreign, "keep me");

        WebClientPublisher.removeGenerated(classes, "/grpc/");

        assertThat(js).doesNotExist();
        assertThat(Files.readString(dts)).isEqualTo("export const mine: boolean;\n");
        assertThat(Files.readString(foreign)).isEqualTo("keep me");
    }

    @Test
    void urlPathBecomesAResourceDirectory() {
        assertThat(WebClientPublisher.relativeResourceDir("/grpc/")).isEqualTo(Path.of("grpc"));
        assertThat(WebClientPublisher.relativeResourceDir("/api/grpc")).isEqualTo(Path.of("api/grpc"));
        assertThat(WebClientPublisher.relativeResourceDir(null)).isEqualTo(Path.of("grpc"));
        assertThatThrownBy(() -> WebClientPublisher.relativeResourceDir("/../etc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static String format(LogRecord record) {
        String message = record.getMessage();
        Object[] parameters = record.getParameters();
        if (message != null && parameters != null && parameters.length > 0 && message.contains("%s")) {
            return String.format(message, parameters);
        }
        return message;
    }
}
