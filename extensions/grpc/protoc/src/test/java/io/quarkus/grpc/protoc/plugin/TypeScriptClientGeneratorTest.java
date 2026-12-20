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
import io.quarkus.grpc.protoc.plugin.TypeScriptClientGenerator.GeneratedFile;

class TypeScriptClientGeneratorTest {

    @Test
    void rendersOneModulePerServiceAndSharedTypes() {
        GeneratedClient client = TypeScriptClientGenerator.render(java.util.List.of(shelfProto()));
        String javascript = client.content("shelf.Shelf.js");
        String declarations = client.content("shelf.Shelf.d.ts");
        String types = client.content("types.d.ts");
        String index = client.content("index.js");

        assertThat(javascript).startsWith(TypeScriptClientGenerator.GENERATED_HEADER);
        assertThat(declarations).startsWith(TypeScriptClientGenerator.GENERATED_HEADER);
        assertThat(types).contains("export type Color = \"RED\" | \"BLUE\";");
        assertThat(types).contains("export interface Nested {\n  label?: string;\n}");
        assertThat(types).contains("export interface Item {");
        assertThat(types).contains("itemId?: string;");
        assertThat(types).contains("count?: number;");
        assertThat(types).contains("color?: Color;");
        assertThat(types).contains("nested?: Nested;");
        assertThat(types).contains("tag?: string[];");
        assertThat(declarations).contains("import type { Item } from \"./types.js\";");
        assertThat(declarations)
                .contains("export function getItem(input: Item, init?: RequestInit): Promise<Item>;");
        assertThat(declarations)
                .contains("export function watchItem(input: Item, init?: RequestInit): AsyncGenerator<Item>;");
        assertThat(declarations)
                .contains("export function createItem(input: Item, init?: RequestInit): Promise<Item>;");
        assertThat(declarations).contains("Skipped Upload");
        assertThat(declarations).doesNotContain("function upload");
        assertThat(declarations).doesNotContain("JSON.stringify");
        assertThat(declarations).doesNotContain("export interface");

        assertThat(javascript).contains("export async function getItem(input, init) {");
        assertThat(javascript).contains("/v1/items/${encodeURIComponent(String(input.itemId ?? \"\"))}");
        assertThat(javascript).contains("query.set(\"count\"");
        assertThat(javascript).contains("export async function* watchItem(input, init) {");
        assertThat(javascript).contains("text/event-stream");
        assertThat(javascript).contains("JSON.stringify(input)");
        assertThat(javascript).contains("export async function createItem(input, init) {");
        assertThat(javascript).contains("Skipped Upload");
        assertThat(javascript).doesNotContain("function upload");
        assertThat(javascript).doesNotContain("export interface");
        assertThat(javascript).doesNotContain(" as ");
        assertThat(javascript).doesNotContain(": Promise");
        assertThat(javascript).doesNotContain("getItem2");
        assertThat(index).isEqualTo(client.content("index.d.ts"));
        assertThat(index).contains("export * as Shelf from \"./shelf.Shelf.js\";");
        assertThat(client.content("client.js")).isNull();
        assertThat(client.content("types.js")).isNull();
    }

    @Test
    void customVerbIsSentAsTheFetchMethod() {
        FileDescriptorProto proto = shelfProto().toBuilder()
                .setService(0, shelfProto().getService(0).toBuilder()
                        .addMethod(MethodDescriptorProto.newBuilder()
                                .setName("SearchItems")
                                .setInputType(".shelf.Item")
                                .setOutputType(".shelf.Item")
                                .setOptions(DescriptorProtos.MethodOptions.newBuilder()
                                        .setExtension(AnnotationsProto.http, HttpRule.newBuilder()
                                                .setCustom(com.google.api.CustomHttpPattern.newBuilder()
                                                        .setKind("SEARCH")
                                                        .setPath("/v1/items/{item_id}:search"))
                                                .build()))))
                .build();
        GeneratedClient client = TypeScriptClientGenerator.render(java.util.List.of(proto));
        String javascript = client.content("shelf.Shelf.js");
        String declarations = client.content("shelf.Shelf.d.ts");

        assertThat(javascript).contains("export async function searchItems(input, init) {");
        assertThat(javascript).contains("method: \"SEARCH\"");
        assertThat(javascript).contains("/v1/items/${encodeURIComponent(String(input.itemId ?? \"\"))}:search");
        assertThat(declarations)
                .contains("export function searchItems(input: Item, init?: RequestInit): Promise<Item>;");
    }

    @Test
    void sameNamesInTwoPackagesStayDistinct() {
        GeneratedClient client = TypeScriptClientGenerator.render(java.util.List.of(catalogProto("shelf"),
                catalogProto("warehouse")));

        String shelf = client.content("shelf.Shelf.js");
        String warehouse = client.content("warehouse.Shelf.js");
        assertThat(shelf).contains("export async function getItem(input, init) {");
        assertThat(shelf).contains("export async function getItemBinding1(input, init) {");
        assertThat(shelf).doesNotContain("getItem2");
        assertThat(warehouse).contains("export async function getItem(input, init) {");
        assertThat(warehouse).doesNotContain("getItem2");
        assertThat(warehouse).doesNotContain("getItemBinding1");

        String types = client.content("types.d.ts");
        assertThat(types).contains("export interface shelf_Item {");
        assertThat(types).contains("export interface warehouse_Item {");
        assertThat(types).contains("export type shelf_Color = \"RED\" | \"BLUE\";");
        assertThat(types).contains("export type warehouse_Color = \"RED\" | \"BLUE\";");
        assertThat(types).doesNotContain("export interface Item {");
        assertThat(types).doesNotContain("export type Color =");

        assertThat(client.content("shelf.Shelf.d.ts"))
                .contains("import type { shelf_Item } from \"./types.js\";")
                .contains("export function getItem(input: shelf_Item, init?: RequestInit): Promise<shelf_Item>;")
                .contains("export function getItemBinding1(input: shelf_Item, init?: RequestInit): Promise<shelf_Item>;");
        assertThat(client.content("index.js"))
                .contains("export * as shelf_Shelf from \"./shelf.Shelf.js\";")
                .contains("export * as warehouse_Shelf from \"./warehouse.Shelf.js\";")
                .doesNotContain("export * as Shelf from");
    }

    @Test
    void nodeImportsTheModule() throws Exception {
        assumeTrue(commandAvailable("node"), "node is not installed; Quarkus CI does not require it");
        Path dir = writeClient(Files.createTempDirectory("quarkus-grpc-web"));
        Files.writeString(dir.resolve("check.mjs"), """
                import { Shelf } from "./index.js";
                import { getItem, watchItem, createItem } from "./shelf.Shelf.js";
                if (typeof Shelf.getItem !== "function") process.exit(2);
                if (Shelf.watchItem.constructor.name !== "AsyncGeneratorFunction") process.exit(3);
                if (typeof getItem !== "function" || typeof createItem !== "function") process.exit(4);
                if (watchItem.constructor.name !== "AsyncGeneratorFunction") process.exit(5);
                """);

        assertThat(run(dir, "node", "--check", "index.js")).isZero();
        assertThat(run(dir, "node", "--check", "shelf.Shelf.js")).isZero();
        assertThat(run(dir, "node", "check.mjs")).isZero();
    }

    @Test
    void tscChecksUsageAgainstTheDeclarations() throws Exception {
        assumeTrue(commandAvailable("node"), "node is not installed; Quarkus CI does not require it");
        assumeTrue(commandAvailable("tsc"), "tsc is not installed; the declaration check is skipped without adding npm");
        Path dir = writeClient(Files.createTempDirectory("quarkus-grpc-web"));
        Files.writeString(dir.resolve("usage.ts"), """
                import { Shelf } from "./index.js";
                import type { Item } from "./types.js";

                async function main(): Promise<void> {
                  const item: Item = { itemId: "1", count: 2, color: "RED", nested: { label: "n" }, tag: ["a"] };
                  const loaded: Promise<Item> = Shelf.getItem(item);
                  const stream: AsyncGenerator<Item> = Shelf.watchItem(item);
                  void loaded;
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
        for (GeneratedFile file : client.files()) {
            Files.writeString(dir.resolve(file.name()), file.content());
        }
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

    private static FileDescriptorProto catalogProto(String packageName) {
        String itemType = "." + packageName + ".Item";
        HttpRule.Builder rule = HttpRule.newBuilder().setGet("/v1/" + packageName + "/{item_id}");
        if ("shelf".equals(packageName)) {
            rule.addAdditionalBindings(HttpRule.newBuilder().setGet("/v1/shelf/legacy/{item_id}"));
        }
        DescriptorProto item = DescriptorProto.newBuilder()
                .setName("Item")
                .addField(FieldDescriptorProto.newBuilder()
                        .setName("color")
                        .setNumber(1)
                        .setJsonName("color")
                        .setType(FieldDescriptorProto.Type.TYPE_ENUM)
                        .setTypeName("." + packageName + ".Color")
                        .setLabel(FieldDescriptorProto.Label.LABEL_OPTIONAL))
                .build();
        return FileDescriptorProto.newBuilder()
                .setName(packageName + ".proto")
                .setPackage(packageName)
                .addEnumType(EnumDescriptorProto.newBuilder()
                        .setName("Color")
                        .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("RED").setNumber(0))
                        .addValue(DescriptorProtos.EnumValueDescriptorProto.newBuilder().setName("BLUE").setNumber(1)))
                .addMessageType(item)
                .addService(ServiceDescriptorProto.newBuilder()
                        .setName("Shelf")
                        .addMethod(MethodDescriptorProto.newBuilder()
                                .setName("GetItem")
                                .setInputType(itemType)
                                .setOutputType(itemType)
                                .setOptions(DescriptorProtos.MethodOptions.newBuilder()
                                        .setExtension(AnnotationsProto.http, rule.build()))))
                .build();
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
