package io.quarkus.grpc.server.web;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import io.quarkus.grpc.web.test.HelloReply;
import io.quarkus.grpc.web.test.HelloRequest;
import io.vertx.core.MultiMap;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;

/**
 * Minimal gRPC-Web caller for tests. Speaks the binary and base64 framings Vert.x implements.
 */
public final class GrpcWebClient implements AutoCloseable {

    public static final String UNARY = "/grpcweb.WebGreeter/SayHello";
    public static final String SERVER_STREAM = "/grpcweb.WebGreeter/SayHelloStream";
    public static final String GRPC_WEB = "application/grpc-web+proto";
    public static final String GRPC_WEB_TEXT = "application/grpc-web-text+proto";
    public static final String GRPC = "application/grpc";

    private final Vertx vertx = Vertx.vertx();
    private final int port;
    private final Consumer<HttpClientOptions> customizer;

    public GrpcWebClient(int port) {
        this(port, options -> {
        });
    }

    /**
     * @param customizer applied after the protocol version is set, for example to enable TLS
     */
    public GrpcWebClient(int port, Consumer<HttpClientOptions> customizer) {
        this.port = port;
        this.customizer = customizer;
    }

    public Exchange exchange(HttpVersion version, HttpMethod method, String path, String contentType, Buffer body,
            MultiMap headers) throws Exception {
        HttpClientOptions options = new HttpClientOptions()
                .setProtocolVersion(version)
                .setHttp2ClearTextUpgrade(false);
        customizer.accept(options);
        HttpClient client = vertx.createHttpClient(options);
        try {
            var request = client.request(method, port, "localhost", path)
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
            if (contentType != null) {
                request.putHeader(HttpHeaders.CONTENT_TYPE, contentType);
            }
            request.putHeader("x-grpc-web", "1");
            if (headers != null) {
                headers.forEach(entry -> request.putHeader(entry.getKey(), entry.getValue()));
            }
            // Subscribe before the request is ended so the chunk carried with the response
            // headers is not discarded. response.body() drops that chunk on HTTP/1.1.
            Buffer responseBody = Buffer.buffer();
            int[] status = new int[1];
            MultiMap[] responseHeaders = new MultiMap[1];
            HttpVersion[] versions = new HttpVersion[1];
            java.util.concurrent.CompletableFuture<Void> done = new java.util.concurrent.CompletableFuture<>();
            request.response().onComplete(ar -> {
                if (ar.failed()) {
                    done.completeExceptionally(ar.cause());
                    return;
                }
                HttpClientResponse response = ar.result();
                status[0] = response.statusCode();
                responseHeaders[0] = response.headers();
                versions[0] = response.version();
                response.handler(responseBody::appendBuffer);
                response.exceptionHandler(done::completeExceptionally);
                response.endHandler(v -> done.complete(null));
                response.resume();
            });
            (body == null ? request.end() : request.end(body))
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
            done.get(10, TimeUnit.SECONDS);
            return new Exchange(status[0], responseHeaders[0], responseBody, versions[0]);
        } finally {
            client.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    public Result unary(HttpVersion version, String contentType) throws Exception {
        return call(version, UNARY, contentType);
    }

    public Result serverStream(HttpVersion version, String contentType) throws Exception {
        return call(version, SERVER_STREAM, contentType);
    }

    public Exchange preflight(String origin) throws Exception {
        MultiMap headers = MultiMap.caseInsensitiveMultiMap()
                .add(HttpHeaders.ORIGIN, origin)
                .add(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .add(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type,x-grpc-web");
        return exchange(HttpVersion.HTTP_1_1, HttpMethod.OPTIONS, UNARY, null, null, headers);
    }

    public Result call(HttpVersion version, String path, String contentType) throws Exception {
        return call(version, path, contentType, null);
    }

    public Result call(HttpVersion version, String path, String contentType, MultiMap headers) throws Exception {
        boolean text = contentType != null && contentType.startsWith("application/grpc-web-text");
        Buffer frame = grpcFrame(HelloRequest.newBuilder().setName("Neo").build().toByteArray());
        Buffer body = text ? Buffer.buffer(Base64.getEncoder().encode(frame.getBytes())) : frame;
        Exchange exchange = exchange(version, HttpMethod.POST, path, contentType, body, headers);
        String preview = exchange.body() == null ? "null"
                : "len=" + exchange.body().length() + " hex=" + hexPrefix(exchange.body()) + " text="
                        + exchange.body().toString(StandardCharsets.UTF_8);
        if (exchange.status() != 200) {
            return new Result(exchange.status(), exchange.headers(), List.of(), "", preview, exchange.version());
        }
        byte[] raw = text ? decodeConcatenatedBase64(exchange.body().toString(StandardCharsets.US_ASCII))
                : exchange.body().getBytes();
        Parsed parsed = parseFrames(raw);
        return new Result(exchange.status(), exchange.headers(), parsed.messages(), parsed.trailers(), preview,
                exchange.version());
    }

    @Override
    public void close() {
        vertx.close().toCompletionStage().toCompletableFuture().join();
    }

    private static String hexPrefix(Buffer body) {
        int n = Math.min(body.length(), 48);
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < n; i++) {
            hex.append(String.format("%02x", body.getByte(i)));
        }
        return hex.toString();
    }

    static Buffer grpcFrame(byte[] message) {
        Buffer frame = Buffer.buffer(5 + message.length);
        frame.appendByte((byte) 0);
        frame.appendInt(message.length);
        frame.appendBytes(message);
        return frame;
    }

    static byte[] decodeConcatenatedBase64(String value) {
        String compact = value.replace("\r", "").replace("\n", "").replace(" ", "");
        Buffer decoded = Buffer.buffer();
        int index = 0;
        while (index < compact.length()) {
            int end = index;
            while (end < compact.length() && compact.charAt(end) != '=') {
                end++;
            }
            while (end < compact.length() && compact.charAt(end) == '=') {
                end++;
            }
            if (end == index) {
                break;
            }
            String chunk = compact.substring(index, end);
            if (chunk.indexOf('=') < 0) {
                int pad = (4 - (chunk.length() % 4)) % 4;
                chunk = chunk + "=".repeat(pad);
            }
            decoded.appendBytes(Base64.getDecoder().decode(chunk));
            index = end;
        }
        return decoded.getBytes();
    }

    static Parsed parseFrames(byte[] raw) throws Exception {
        List<String> messages = new ArrayList<>();
        String trailers = "";
        int index = 0;
        while (index + 5 <= raw.length) {
            int flag = raw[index] & 0xff;
            int length = ((raw[index + 1] & 0xff) << 24)
                    | ((raw[index + 2] & 0xff) << 16)
                    | ((raw[index + 3] & 0xff) << 8)
                    | (raw[index + 4] & 0xff);
            index += 5;
            if (length < 0 || index + length > raw.length) {
                break;
            }
            byte[] payload = new byte[length];
            System.arraycopy(raw, index, payload, 0, length);
            index += length;
            if ((flag & 0x80) == 0) {
                messages.add(HelloReply.parseFrom(payload).getMessage());
            } else {
                trailers = new String(payload, StandardCharsets.US_ASCII);
            }
        }
        return new Parsed(messages, trailers);
    }

    public record Exchange(int status, MultiMap headers, Buffer body, HttpVersion version) {
    }

    public record Result(int status, MultiMap headers, List<String> messages, String trailers, String bodyPreview,
            HttpVersion version) {
    }

    private record Parsed(List<String> messages, String trailers) {
    }
}
