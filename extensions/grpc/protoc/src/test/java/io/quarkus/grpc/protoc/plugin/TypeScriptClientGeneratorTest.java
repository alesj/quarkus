package io.quarkus.grpc.protoc.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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

class TypeScriptClientGeneratorTest {

    @Test
    void rendersMessagesEnumsPathTemplatesAndStreaming() {
        String typescript = TypeScriptClientGenerator.render(java.util.List.of(shelfProto()));

        assertThat(typescript).contains("export type Color = \"RED\" | \"BLUE\";");
        assertThat(typescript).contains("export interface Nested {\n  label?: string;\n}");
        assertThat(typescript).contains("export interface Item {");
        assertThat(typescript).contains("itemId?: string;");
        assertThat(typescript).contains("count?: number;");
        assertThat(typescript).contains("color?: Color;");
        assertThat(typescript).contains("nested?: Nested;");
        assertThat(typescript).contains("tag?: string[];");
        assertThat(typescript).contains("export async function getItem(input: Item, init?: RequestInit): Promise<Item>");
        assertThat(typescript).contains("/v1/items/${encodeURIComponent(String(input.itemId ?? \"\"))}");
        assertThat(typescript).contains("query.set(\"count\"");
        assertThat(typescript)
                .contains("export async function* watchItem(input: Item, init?: RequestInit): AsyncGenerator<Item>");
        assertThat(typescript).contains("text/event-stream");
        assertThat(typescript).contains("JSON.stringify(input)");
        assertThat(typescript).contains("export async function createItem(input: Item, init?: RequestInit): Promise<Item>");
        assertThat(typescript).contains("Skipped Upload");
        assertThat(typescript).doesNotContain("function upload");
    }

    @Test
    void nodeCanParseTheGeneratedClient() throws Exception {
        assumeTrue(new ProcessBuilder("node", "--version").start().waitFor() == 0,
                "node is not installed; Quarkus CI does not require it");
        Path file = Files.createTempFile("quarkus-grpc-client", ".ts");
        Files.writeString(file, TypeScriptClientGenerator.render(java.util.List.of(shelfProto())));
        Process process = new ProcessBuilder("node", "--experimental-strip-types", "--check", file.toString())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes());
        assertThat(process.waitFor()).as(output).isZero();
    }

    @Test
    void typescriptParameterIsParsed() {
        assertThat(MutinyGrpcGenerator.typescriptOutput(null)).isNull();
        assertThat(MutinyGrpcGenerator.typescriptOutput("typescript_out=/tmp/grpc/client.ts"))
                .isEqualTo(java.nio.file.Path.of("/tmp/grpc/client.ts"));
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
