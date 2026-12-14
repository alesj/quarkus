package io.quarkus.grpc.codegen;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import org.jboss.logmanager.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.grpc.codegen.WebClientPublisher.Locations;
import io.quarkus.grpc.codegen.WebClientPublisher.WriteResult;

class WebClientPublisherTest {

    private static final String HEADER = WebClientPublisher.GENERATED_HEADER;
    private static final String INDEX = HEADER + "\nexport * as Shelf from \"./shelf.Shelf.js\";\n";
    private static final String SERVICE = HEADER + "\nexport async function getItem() {}\n";
    private static final String TYPES = HEADER + "\nexport interface Item {}\n";
    private static final FileTime FIXED_TIME = FileTime.fromMillis(1_700_000_000_000L);

    @TempDir
    Path temp;

    @Test
    void writesClasspathAndOutputDirCopiesWithTheHeader() throws Exception {
        Path classes = temp.resolve("classes");
        Path project = temp.resolve("project");

        WebClientPublisher.publish(modules(), new Locations(classes, List.of(), project, "/grpc/", "src/generated"));

        Path served = classes.resolve("META-INF/resources/grpc/shelf.Shelf.js");
        assertThat(Files.readString(served)).isEqualTo(SERVICE);
        assertThat(Files.readString(classes.resolve("META-INF/resources/grpc/index.js"))).isEqualTo(INDEX);
        assertThat(Files.readString(classes.resolve("META-INF/resources/grpc/types.d.ts"))).isEqualTo(TYPES);
        assertThat(Files.readString(project.resolve("src/generated/shelf.Shelf.js"))).isEqualTo(SERVICE);
        assertThat(Files.readString(project.resolve("src/generated/index.js"))).isEqualTo(INDEX);
        assertThat(classes.resolve("META-INF/resources/grpc/client.js")).doesNotExist();
    }

    @Test
    void unchangedContentIsNotRewritten() throws Exception {
        Path classes = temp.resolve("classes");
        Locations locations = new Locations(classes, List.of(), temp, "/api/grpc", null);
        WebClientPublisher.publish(modules(), locations);

        Path served = classes.resolve("META-INF/resources/api/grpc/shelf.Shelf.js");
        Files.setLastModifiedTime(served, FIXED_TIME);
        Files.setLastModifiedTime(classes.resolve("META-INF/resources/api/grpc/index.js"), FIXED_TIME);

        assertThat(WebClientPublisher.writeGenerated(served, SERVICE)).isEqualTo(WriteResult.UNCHANGED);
        WebClientPublisher.publish(modules(), locations);

        assertThat(Files.getLastModifiedTime(served)).isEqualTo(FIXED_TIME);
        assertThat(Files.getLastModifiedTime(classes.resolve("META-INF/resources/api/grpc/index.js"))).isEqualTo(FIXED_TIME);
    }

    @Test
    void fileWithoutHeaderIsNotOverwritten() throws Exception {
        Path classes = temp.resolve("classes");
        Path project = temp.resolve("project");
        Path foreign = project.resolve("src/web/shelf.Shelf.js");
        Files.createDirectories(foreign.getParent());
        Files.writeString(foreign, "export const mine = true;\n");
        Files.setLastModifiedTime(foreign, FIXED_TIME);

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
            WebClientPublisher.publish(modules(), new Locations(classes, List.of(), project, "/grpc/", "src/web"));
        } finally {
            logger.removeHandler(handler);
        }

        assertThat(Files.readString(foreign)).isEqualTo("export const mine = true;\n");
        assertThat(Files.getLastModifiedTime(foreign)).isEqualTo(FIXED_TIME);
        assertThat(Files.readString(classes.resolve("META-INF/resources/grpc/shelf.Shelf.js"))).isEqualTo(SERVICE);
        assertThat(warnings).anyMatch(message -> message.contains(foreign.toString()))
                .anyMatch(message -> message.contains("does not contain the Quarkus gRPC generated-file header"));
    }

    @Test
    void userResourceWinsAndAPreviousGeneratedCopyIsRemoved() throws Exception {
        Path classes = temp.resolve("classes");
        Path source = temp.resolve("src/main/resources");
        Path user = source.resolve("META-INF/resources/grpc/shelf.Shelf.js");
        Files.createDirectories(user.getParent());
        Files.writeString(user, "export const fromSource = true;\n");

        Path generated = classes.resolve("META-INF/resources/grpc/shelf.Shelf.js");
        Files.createDirectories(generated.getParent());
        Files.writeString(generated, SERVICE);

        WebClientPublisher.publish(modules(), new Locations(classes, List.of(source), temp, "/grpc/", null));

        assertThat(generated).doesNotExist();
        assertThat(Files.readString(user)).isEqualTo("export const fromSource = true;\n");
        assertThat(Files.readString(classes.resolve("META-INF/resources/grpc/index.js"))).isEqualTo(INDEX);
    }

    @Test
    void removingAServiceDeletesTheStaleModule() throws Exception {
        Path classes = temp.resolve("classes");
        Path directory = classes.resolve("META-INF/resources/grpc");
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("old.Service.js"), HEADER + "\nexport async function gone() {}\n");
        Files.writeString(directory.resolve("old.Service.d.ts"), HEADER + "\nexport function gone(): Promise<void>;\n");
        Files.writeString(directory.resolve("client.js"), HEADER + "\nexport async function getItem() {}\n");
        Files.writeString(directory.resolve("notes.txt"), "keep me");
        Files.writeString(directory.resolve("local.js"), "export const mine = true;\n");

        WebClientPublisher.publish(modules(), new Locations(classes, List.of(), temp, "/grpc/", null));

        assertThat(directory.resolve("old.Service.js")).doesNotExist();
        assertThat(directory.resolve("old.Service.d.ts")).doesNotExist();
        assertThat(directory.resolve("client.js")).doesNotExist();
        assertThat(Files.readString(directory.resolve("notes.txt"))).isEqualTo("keep me");
        assertThat(Files.readString(directory.resolve("local.js"))).isEqualTo("export const mine = true;\n");
        assertThat(directory.resolve("shelf.Shelf.js")).isRegularFile();
    }

    @Test
    void disablingRemovesGeneratedClasspathFilesOnly() throws Exception {
        Path classes = temp.resolve("classes");
        Path directory = classes.resolve("META-INF/resources/grpc");
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("shelf.Shelf.js"), SERVICE);
        Files.writeString(directory.resolve("index.js"), INDEX);
        Files.writeString(directory.resolve("custom.d.ts"), "export const mine: boolean;\n");
        Files.writeString(directory.resolve("notes.txt"), "keep me");

        WebClientPublisher.removeGenerated(classes, "/grpc/");

        assertThat(directory.resolve("shelf.Shelf.js")).doesNotExist();
        assertThat(directory.resolve("index.js")).doesNotExist();
        assertThat(Files.readString(directory.resolve("custom.d.ts"))).isEqualTo("export const mine: boolean;\n");
        assertThat(Files.readString(directory.resolve("notes.txt"))).isEqualTo("keep me");
    }

    @Test
    void urlPathBecomesAResourceDirectory() {
        assertThat(WebClientPublisher.relativeResourceDir("/grpc/")).isEqualTo(Path.of("grpc"));
        assertThat(WebClientPublisher.relativeResourceDir("/api/grpc")).isEqualTo(Path.of("api/grpc"));
        assertThat(WebClientPublisher.relativeResourceDir(null)).isEqualTo(Path.of("grpc"));
        assertThatThrownBy(() -> WebClientPublisher.relativeResourceDir("/../etc"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Map<String, String> modules() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("index.js", INDEX);
        files.put("index.d.ts", INDEX);
        files.put("types.d.ts", TYPES);
        files.put("shelf.Shelf.js", SERVICE);
        files.put("shelf.Shelf.d.ts", HEADER + "\nexport function getItem(input: Item): Promise<Item>;\n");
        return files;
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
