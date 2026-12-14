package io.quarkus.grpc.protoc.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.google.api.AnnotationsProto;
import com.google.api.HttpRule;
import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;

import io.quarkus.grpc.protoc.plugin.TypeScriptClientGenerator.GeneratedClient;

class TypeScriptClientGeneratorTest {

    @Test
    void rendersJavascriptModuleAndDeclarations() {
        GeneratedClient client = TypeScriptClientGenerator.render(java.util.List.of(shelfProto()));

        assertThat(client.javascript()).startsWith(TypeScriptClientGenerator.GENERATED_HEADER);
        assertThat(client.declarations()).startsWith(TypeScriptClientGenerator.GENERATED_HEADER);

        assertThat(client.declarations()).contains("export type Color = \"RED\" | \"BLUE\";");
        assertThat(client.declarations()).contains("export interface Nested {\n  label?: string;\n}");
        assertThat(client.declarations()).contains("export interface Item {");
        assertThat(client.declarations()).contains("itemId?: string;");
        assertThat(client.declarations()).contains("count?: number;");
        assertThat(client.declarations()).contains("color?: Color;");
        assertThat(client.declarations()).contains("nested?: Nested;");
        assertThat(client.declarations()).contains("tag?: string[];");
        assertThat(client.declarations())
                .contains("export function getItem(input: Item, init?: RequestInit): Promise<Item>;");
        assertThat(client.declarations())
                .contains("export function watchItem(input: Item, init?: RequestInit): AsyncGenerator<Item>;");
        assertThat(client.declarations())
                .contains("export function createItem(input: Item, init?: RequestInit): Promise<Item>;");
        assertThat(client.declarations()).contains("Skipped Upload");
        assertThat(client.declarations()).doesNotContain("function upload");
        assertThat(client.declarations()).doesNotContain("JSON.stringify");

        assertThat(client.javascript()).contains("export async function getItem(input, init) {");
        assertThat(client.javascript()).contains("/v1/items/${encodeURIComponent(String(input.itemId ?? \"\"))}");
        assertThat(client.javascript()).contains("query.set(\"count\"");
        assertThat(client.javascript()).contains("export async function* watchItem(input, init) {");
        assertThat(client.javascript()).contains("text/event-stream");
        assertThat(client.javascript()).contains("JSON.stringify(input)");
        assertThat(client.javascript()).contains("export async function createItem(input, init) {");
        assertThat(client.javascript()).contains("Skipped Upload");
        assertThat(client.javascript()).doesNotContain("function upload");
        assertThat(client.javascript()).doesNotContain("export interface");
        assertThat(client.javascript()).doesNotContain(" as ");
        assertThat(client.javascript()).doesNotContain(": Promise");
    }

    @Test
    void nodeImportsTheModule() throws Exception {
        assumeTrue(commandAvailable("node"), "node is not installed; Quarkus CI does not require it");
        Path dir = writeClient(Files.createTempDirectory("quarkus-grpc-web"));
        Files.writeString(dir.resolve("check.mjs"), """
                import { getItem, watchItem, createItem } from "./client.js";
                if (typeof getItem !== "function") process.exit(2);
                if (watchItem.constructor.name !== "AsyncGeneratorFunction") process.exit(3);
                if (typeof createItem !== "function") process.exit(4);
                """);

        assertThat(run(dir, "node", "--check", "client.js")).isZero();
        assertThat(run(dir, "node", "check.mjs")).isZero();
    }

    @Test
    void tscChecksUsageAgainstTheDeclarations() throws Exception {
        assumeTrue(commandAvailable("node"), "node is not installed; Quarkus CI does not require it");
        assumeTrue(commandAvailable("tsc"), "tsc is not installed; the declaration check is skipped without adding npm");
        Path dir = writeClient(Files.createTempDirectory("quarkus-grpc-web"));
        Files.writeString(dir.resolve("usage.ts"), """
                import { getItem, watchItem } from "./client.js";

                async function main(): Promise<void> {
                  const item = await getItem({ itemId: "1", count: 2, color: "RED", nested: { label: "n" }, tag: ["a"] });
                  const stream = watchItem({ itemId: "1" });
                  void item;
                  void stream;
                }
                void main();
                """);
        assertThat(run(dir, "tsc", "--noEmit", "--strict", "--module", "nodenext", "--moduleResolution", "nodenext",
                "--target", "es2022", "--lib", "es2022,dom", "usage.ts")).isZero();
    }

    private static Path writeClient(Path dir) throws IOException {
        GeneratedClient client = TypeScriptClientGenerator.render(java.util.List.of(shelfProto()));
        Files.writeString(dir.resolve("package.json"), "{\"type\":\"module\"}\n");
        Files.writeString(dir.resolve("client.js"), client.javascript());
        Files.writeString(dir.resolve("client.d.ts"), client.declarations());
        return dir;
    }

    @Test
    void webClientParameterIsParsed() {
        assertThat(MutinyGrpcGenerator.webClientOutput(null)).isNull();
        assertThat(MutinyGrpcGenerator.webClientOutput("web_client_out=/tmp/grpc"))
                .isEqualTo(java.nio.file.Path.of("/tmp/grpc"));
        assertThat(MutinyGrpcGenerator.webClientOutput("other=1, web_client_out=/tmp/grpc")).isEqualTo(Path.of("/tmp/grpc"));
    }

    private static int run(Path directory, String... command) throws Exception {
        Process process = new ProcessBuilder(command)
                .directory(directory.toFile())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes());
        int status = process.waitFor();
        assertThat(status).as(output).isZero();
        return status;
    }

    private static boolean commandAvailable(String command) {
        try {
            Process process = new ProcessBuilder(command, "--version")
                    .redirectErrorStream(true)
                    .start();
            process.getInputStream().readAllBytes();
            return process.waitFor() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static FileDescriptorProto shelfProto() {
        EnumDescriptorProto color = EnumDescriptorProto.newBuilder()
                .setName("Color")
                .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("RED").setNumber(0))
                .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("BLUE").setNumber(1))
                .build();
        DescriptorProto nested = DescriptorProto.newBuilder()
                .setName("Nested")
                .addField(field("label", 1, FieldDescriptorProto.Type.TYPE_STRING, "label"))
                .build();
        DescriptorProto item = DescriptorProto.newBuilder()
                .setName("Item")
                .addField(field("item_id", 1, FieldDescriptorProto.Type.TYPE_STRING, "itemId"))
                .addField(field("count", 2, FieldDescriptorProto.Type.TYPE_INT32, "count"))
                .addField(FieldDescriptorProto.newBuilder()
                        .setName("color")
                        .setNumber(3)
                        .setJsonName("color")
                        .setType(FieldDescriptorProto.Type.TYPE_ENUM)
                        .setTypeName(".shelf.Color")
                        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL))
                .addField(FieldDescriptorProto.newBuilder()
                        .setName("nested")
                        .setNumber(4)
                        .setJsonName("nested")
                        .setType(FieldDescriptorProto.Type.TYPE_MESSAGE)
                        .setTypeName(".shelf.Nested")
                        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL))
                .addField(FieldDescriptorProto.newBuilder()
                        .setName("tag")
                        .setNumber(5)
                        .setJsonName("tag")
                        .setType(FieldDescriptorProto.Type.TYPE_STRING)
                        .setLabel(FieldDescriptorProto.Label.LABEL_REPEATED))
                .build();

        return FileDescriptorProto.newBuilder()
                .setName("shelf.proto")
                .setPackage("shelf")
                .addEnumType(color)
                .addMessageType(nested)
                .addMessageType(item)
                .addService(ServiceDescriptorProto.newBuilder()
                        .setName("Shelf")
                        .addMethod(rpc("GetItem", "/v1/items/{item_id}", "get", false))
                        .addMethod(rpc("WatchItem", "/v1/items/{item_id}/watch", "get", true))
                        .addMethod(rpc("CreateItem", "/v1/items", "post", false))
                        .addMethod(MethodDescriptorProto.newBuilder()
                                .setName("Upload")
                                .setInputType(".shelf.Item")
                                .setOutputType(".shelf.Item")
                                .setClientStreaming(true)
                                .setOptions(DescriptorProtos.MethodOptions.newBuilder()
                                        .setExtension(AnnotationsProto.http, HttpRule.newBuilder()
                                                .setPost("/v1/uploads")
                                                .setBody("*")
                                                .build()))
                                .build()))
                .build();
    }

    private static MethodDescriptorProto rpc(String name, String path, String verb, boolean serverStream) {
        HttpRule.Builder rule = HttpRule.newBuilder();
        if ("post".equals(verb)) {
            rule.setPost(path).setBody("*");
        } else {
            rule.setGet(path);
        }
        return MethodDescriptorProto.newBuilder()
                .setName(name)
                .setInputType(".shelf.Item")
                .setOutputType(".shelf.Item")
                .setServerStreaming(serverStream)
                .setOptions(DescriptorProtos.MethodOptions.newBuilder().setExtension(AnnotationsProto.http, rule.build()))
                .build();
    }

    private static FieldDescriptorProto field(String name, int number, FieldDescriptorProto.Type type, String jsonName) {
        return FieldDescriptorProto.newBuilder()
                .setName(name)
                .setNumber(number)
                .setJsonName(jsonName)
                .setType(type)
                .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL)
                .build();
    }
}
