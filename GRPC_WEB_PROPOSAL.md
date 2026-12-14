# gRPC-Web and browser clients for Quarkus

Implementation proposal. No product code in this commit. It is based on the rebased `grpc-transcoding` branch (Quarkus main as of 2026-12-14, Vert.x **5.2.4**) and on the Vert.x gRPC sources at tag `5.2.4`, not on the plan's premises alone.

That tree compiles. `./mvnw -pl extensions/grpc/protoc,extensions/grpc/runtime,extensions/grpc/deployment -am install -DskipTests` finished with BUILD SUCCESS. The unit tests added by the transcoding work passed: `TranscodingCodegenTest` (12), `GrpcTranscodingPathMatchTest` (6), `TranscodingMethodCollectionTest` (9), `TranscodingBuildStepTest` (1). `integration-tests/grpc-transcoding` was not run.

The interesting correction: Quarkus no longer has a separate gRPC server. Browser gRPC-Web over HTTPS may already pass the routing check. HTTP/JSON transcoding is mostly PR 56539, and the gap that blocks server-streaming / SSE is in the generated stub, not in a missing Vert.x module.

## What is actually true

### There is one server, on the Quarkus HTTP router

Commit `291f85822f6` (Clement Escoffier, 2026-04-20, "Initial migration of GRPC to Vert.x 5") removed the grpc-java Netty server and client. `GrpcServerConfiguration` no longer has `use-separate-server`, `port`, or `test-port`. The guides (`docs/src/main/asciidoc/grpc-reference.adoc`, `grpc-service-implementation.adoc`) still describe that property. They are stale.

`GrpcServerProcessor.initializeServer` always mounts Vert.x `GrpcIoServer` on a Vert.x `Router`:

- `quarkus.http.root-path=/` (the default): the application HTTP router, which already has the CORS filter and the HTTP security filters.
- any other root path: the main router, created so gRPC is not trapped under the HTTP root. Security handlers are copied onto that router. The CORS filter is not.

There is nothing left to enable "in separate-server mode". Do not add `use-separate-server` back for this work.

### Where HTTP/1.x is rejected

`GrpcServerRecorder.isGrpc` (`extensions/grpc/runtime/.../GrpcServerRecorder.java`):

```java
if (HttpVersion.HTTP_1_0.equals(version) || HttpVersion.HTTP_1_1.equals(version)) {
    return false;
}
String header = request.getHeader("content-type");
return header != null && GRPC_CONTENT_TYPE.matcher(header.toLowerCase(Locale.ROOT)).matches();
```

`GRPC_CONTENT_TYPE` is `^application/grpc.*`. That already matches `application/grpc-web`, `application/grpc-web+proto`, `application/grpc-web-text`, and `application/grpc-web-text+proto`.

So:

- gRPC-Web on HTTP/2 is already forwarded to `server.handle()`. `quarkus.http.http2` defaults to `true`. Browsers use HTTP/2 only with TLS, so an HTTPS deployment may already accept gRPC-Web at the routing layer.
- gRPC-Web on HTTP/1.1 is dropped (`ctx.next()`), which is every cleartext browser call and any proxy that downgrades.
- `application/json` does not match. Transcoding depends on the path check added by PR 56539 (`isGrpcTranscoding`), not on this regex.

The same `isGrpc` predicate is used in three places. All three must stay in agreement:

1. The catch-all route that calls `server.handle(ctx.request())`.
2. The security handlers copied onto the main router (`if (!isGrpc && !isGrpcTranscoding) ctx.next()`), which otherwise skip authentication.
3. The main-router failure handler, which today only handles failures when `isGrpc` is true. Transcoding auth failures on a non-default root path are not covered. That is a hole in PR 56539.

### What Vert.x 5.2.4 actually implements

`GrpcServerOptions.DEFAULT_ENABLED_PROTOCOLS` is every `GrpcProtocol`: `HTTP_2`, `TRANSCODING`, `WEB`, `WEB_TEXT`. Quarkus constructs `new GrpcServerOptions()` and does not remove any of them. `ServerBuilderCustomizer` can, but nothing in the gRPC extension does.

From `GrpcProtocol` at tag 5.2.4:

| Protocol | Media type | HTTP versions |
| --- | --- | --- |
| `HTTP_2` | `application/grpc` | HTTP/2 only |
| `WEB` | `application/grpc-web` | all, including HTTP/1.1 |
| `WEB_TEXT` | `application/grpc-web-text` | all, including HTTP/1.1 |
| `TRANSCODING` | `application/json` | all |

`ProtocolSupportTest` in vertx-grpc shows that plain `application/grpc` on HTTP/1.1 is rejected with 415, while `application/grpc-web` is a real protocol on both HTTP/2 and HTTP/1.1, and `application/grpc-web-text` on HTTP/1.1. Disabling the protocol is `options.removeEnabledProtocol(...)`.

Transcoding (module `vertx-grpc-transcoding`, already on the 5.2.4 BOM):

- `google.api.http` rules become `MethodTranscodingOptions` (method, path, body, response body, additional bindings).
- Unary responses are one JSON document.
- Server-streaming responses are chosen from the `Accept` header inside `TranscodingGrpcOutboundStream`: `application/json` is a JSON array (not valid until the closing `]`), `application/x-ndjson` is one object per line, `text/event-stream` is `data: <json>\n\n`. That choice only happens when the method's cardinality is `SERVER_STREAMING` or `BIDI_STREAMING`.
- Client-streaming and bidi are not supported. A gRPC error after streaming has started cannot be mapped cleanly onto the JSON array framing.
- `TranscodingServiceMethodImpl.accept` compares `Content-Type` with **string equality** to `application/json`. A missing header (typical `fetch()` GET) NPEs. `application/json; charset=utf-8` does not match.

vertx-grpc#360 is merged. It landed on the 5.1 line (milestone 5.1.9, merged 2026-09-15) and the behavior is in 5.2.4: `GrpcIoServiceBridgeImpl` does not install `BridgeMessageDecoder` when `Content-Type` is the transcoding media type. Quarkus main depends on `vertx.version` **5.2.4** (`bom/application/pom.xml`). No further Vert.x bump is required for the bridge fix. The Quarkus commit "fix update to 5.2.2" adapted to the 5.2 API (`bridge.handler` instead of `bridge.invoker`, `MessageWeaver` returning `JsonObject`). That API is still the one in 5.2.4.

### Dev-mode proto changes already restart codegen

`GrpcCodeGen` (`extensions/grpc/codegen`) is a `CodeGenProvider` with `inputExtensions()` of `proto` and `inputDirectory()` of `proto` (overridable with `quarkus.grpc.codegen.proto-directory`). `CodeGenWatcher` polls those extensions every 500ms and calls `CodeGenerator.trigger`. A `.proto` edit already regenerates the Java stubs and restarts dev mode. A TypeScript file emitted from the same `trigger()` rides that restart. No new file watcher is required.

## How this sits on PR 56539

PR 56539 is the Phase 2 foundation, and it is not sufficient for a browser.

It already:

- Parses `google.api.http` in `MutinyGrpcGenerator.buildTranscodingContext`, including additional bindings, and skips bidi with a warning.
- Emits `MethodTranscodingOptions` and a public static `TranscodingServiceMethod` from `MutinyStub.mustache`.
- Collects those classes in `GrpcServerProcessor.collectTranscodingClasses` into `TranscodingServiceClassesBuildItem`.
- Registers them in `GrpcServerRecorder` with `server.callHandler(method, new MethodCallHandler(..., bridge.handler(method)))` before `bridge.bind(server)`.
- Admits the request in the router by path prefix (`matchesTranscodingPath`), and applies the copied security handlers to those paths.

It does not:

- Pass `MethodCardinality`. The mustache calls the overload `TranscodingServiceMethod.server(serviceName, methodName, encoder, decoder, options)`. In 5.2.4 that overload stores `null`. `streaming` is then false, so server-streaming is framed as a single JSON value. SSE, NDJSON, and the JSON array never turn on. The cardinality overload exists: `server(..., MethodCardinality, encoder, decoder, options)`.
- Skip client-streaming. Only bidi is ignored. Vert.x will not transcode client-streaming either.
- Set a config kill switch. Any generated `TranscodingServiceMethod` field is registered.
- Normalize `Content-Type` before `server.handle`.
- Register the generated classes for reflection. The recorder does `Class.forName` plus `getFields()` / `field.get(null)`. That needs a `ReflectiveClassBuildItem` (fields) or native image fails.
- Cover the failure handler, or distinguish HTTP method. The router match is path-prefix only; Vert.x then applies method and template. A request that matches the prefix but not the rule is handed to `server.handle` and does not return to the router.
- Test server-streaming. `integration-tests/grpc-transcoding` covers unary GET/POST/PUT with path, query, and body. Every request sets `Content-Type: application/json`, so the GET-without-content-type and SSE paths are untested.

Phase 1 does not depend on this PR. Phase 2 should be a follow-up on top of it, not a rewrite.

## Config

Server flags belong on `GrpcServerConfiguration` (`quarkus.grpc.server.*`), which is runtime. Codegen flags stay on the existing codegen config (`quarkus.grpc.codegen.*` / `quarkus.generate-code.grpc.*`). Do not invent a second CORS implementation.

| Property | Default | Role |
| --- | --- | --- |
| `quarkus.grpc.server.grpc-web` | `false` | Admit `application/grpc-web` and `application/grpc-web-text` on HTTP/1.x, and leave `GrpcProtocol.WEB` and `WEB_TEXT` enabled. When false, call `removeEnabledProtocol` for both so HTTP/2 gRPC-Web is off too. The routing tweak alone does not honor the flag on HTTPS. |
| `quarkus.grpc.server.transcoding` | `true` | Kill switch. When false, do not register transcoding handlers and do not treat those paths as gRPC in the router. The proto annotation remains the feature opt-in. |
| `quarkus.grpc.codegen.web-client` | `false` | Emit `client.js` and `client.d.ts`. Off unless asked. The name is `web-client` because the browser imports JavaScript, not a `.ts` source file. |
| `quarkus.grpc.codegen.web-client.path` | `/grpc/` | URL directory under `quarkus.http.root-path`. The files are `client.js` and `client.d.ts` in that directory. |
| `quarkus.grpc.codegen.web-client.output-dir` | unset | Optional project-relative directory that receives the same two files. |

CORS stays `quarkus.http.cors.*`. gRPC-Web needs, in particular:

- `quarkus.http.cors.origins` set to the browser origin (credentials cannot be used with `*`).
- `quarkus.http.cors.exposed-headers=grpc-status,grpc-message`. The filter's default is to expose nothing, so a browser will not see the gRPC status.
- Request headers can stay at the default (any header is allowed when `quarkus.http.cors.headers` is unset). The ones that matter are `content-type`, `x-grpc-web`, `x-user-agent`, `grpc-timeout`.

`CORSFilter` is installed on the HTTP router at order `-300` (`SecurityHandlerPriorities.CORS` is 300, and filters are ordered at `-priority`). The gRPC route uses the default order `0`, so on the default root path the CORS filter runs first, short-circuits OPTIONS, and calls `next()` for the real request. That is the right design. When `quarkus.http.root-path` is not `/`, gRPC is on the main router and this filter never sees the request. If grpc-web or transcoding is enabled, install the same `CORSFilter` on that main router. Do not duplicate the allow-list logic inside `GrpcServerRecorder`.

## Phase 1 — gRPC-Web

Goal: a browser or `grpc-web` JS client can call the existing protobuf services. This phase does not generate a client and does not speak JSON.

Files:

- `GrpcServerConfiguration`: add `grpcWeb()` with `@WithDefault("false")`.
- `GrpcServerRecorder.buildGrpcServer`: capture `boolean grpcWeb = configuration.grpcWeb()` in the route, the copied security handlers, and the failure handler. Do not put it in a mutable recorder field. The transcoding PR moved `transcodingPaths` to a local for the same dev-mode reason.
- `isGrpc`: keep the HTTP/2 plus `application/grpc*` check for native gRPC. On HTTP/1.0 and HTTP/1.1, return true only when `grpcWeb` is true and the content type starts with `application/grpc-web`. Do not treat plain `application/grpc` as legal on HTTP/1.1. Vert.x answers that with 415, and forwarding it only adds noise.
- When `grpcWeb` is false, `options.removeEnabledProtocol(GrpcProtocol.WEB)` and `WEB_TEXT` before `GrpcIoServer.server(...)`. When true, leave the defaults. Apply this after `ServerBuilderCustomizer` only if we want the flag to win; otherwise document that a customizer can still turn the protocols back on. Prefer applying the flag last so the config is the source of truth.
- `VertxHttpProcessor` / the gRPC processor: when the main router is in use and grpc-web is on, add the existing CORS handler to that router. The processor already special-cases the main router for security.
- Tests under `extensions/grpc/deployment` or a small `integration-tests` module: HTTP/1.1 `POST` with `application/grpc-web` and `application/grpc-web-text` reaches the service; the same call with the flag off does not; plain `application/grpc` on HTTP/1.1 still does not; an OPTIONS preflight from another origin gets `Access-Control-Allow-Origin` and the exposed `grpc-status` header. One test with TLS is enough to show the HTTP/2 path still works. One test with `quarkus.http.root-path=/app` covers the main-router CORS gap.
- Docs: one section in `grpc-reference.adoc`. Fix the `use-separate-server` pages in the same PR or immediately after. They currently tell users to set a property that does not exist.

Out of scope: a generated grpc-web protobuf client. That needs a protobuf runtime in the browser. Phase 3 is the no-dependency client, and it speaks JSON.

Risks:

- Security identity is propagated only when `isGrpc` or `isGrpcTranscoding` is true (`GrpcSecurityInterceptor.propagateSecurityIdentityWithDuplicatedCtx`). Extending `isGrpc` for grpc-web covers it. A separate `isGrpcWeb` that the security path forgets would be an auth bypass, which is the bug PR 56539 fixed for transcoding.
- gRPC-Web trailers are in the body (`grpc-status`, `grpc-message`), not HTTP trailers. Vert.x already does this for `WEB` and `WEB_TEXT`. Quarkus must not buffer or rewrite the response in the route handler. Today it only calls `server.handle`.
- Blocking and `@RunOnVirtualThread` interceptors are grpc-java interceptors on the service definition. They apply to grpc-web because the bridge still uses `ServerCall`. Worth one test with `@Blocking`.
- Native image: no new reflection if we only change the route predicate and `GrpcServerOptions`.
- Default `false` is deliberate. Turning this on exposes every gRPC method to browsers. Do not flip the default until the CORS and security tests exist.

## Phase 2 — HTTP/JSON transcoding

Do this on top of PR 56539. Vert.x already wires the transcoder once a `TranscodingServiceMethod` is registered and the request is passed to `server.handle`. Quarkus should not reimplement path templates, body weaving, or SSE framing.

Changes, in the order they matter:

1. **Cardinality in the stub.** In `MutinyStub.mustache`, call the overload that takes `MethodCardinality`. `MethodContext` already has `isManyInput` / `isManyOutput`. Unary maps to `UNARY`, server-streaming to `SERVER_STREAMING`. Without this, `Accept: text/event-stream` does nothing useful.
2. **Skip client-streaming** the same way bidi is skipped (`MutinyGrpcGenerator.buildMethodContext`). Warn, do not emit a `TranscodingServiceMethod`.
3. **Kill switch** `quarkus.grpc.server.transcoding`. Gate registration and `isGrpcTranscoding` on it.
4. **Content-Type normalization** in the route, only for paths `isGrpcTranscoding` accepts, and only when the header is absent: set `application/json` before `server.handle`. That makes `fetch('/v1/items/1')` work. Do not rewrite an explicit non-JSON type. Charset (`application/json; charset=utf-8`) is a Vert.x `accept()` bug (`TranscodingServiceMethodImpl` uses `String.equals` on the raw header). Fix that upstream, or strip parameters in the Quarkus route before handle. Stripping in Quarkus is the smaller patch and unblocks browsers; file the Vert.x issue anyway because a null header also NPEs inside `accept` if Quarkus ever forgets to set it.
5. **Reflection.** In `collectTranscodingClasses`, produce `ReflectiveClassBuildItem` for each class, with fields. The recorder reads public static fields by reflection.
6. **Failure handler.** `addMainRouterErrorHandler` should use the same predicate as the route (`isGrpc || isGrpcTranscoding`).
7. **Path match.** Keep the prefix check as a cheap reject, but if `server.handle` does not actually dispatch, the request must fall through. Today a prefix hit always consumes the request. That steals overlapping REST routes (`/v1/items-admin` is already rejected by `matchesTranscodingPath`; `/v1/items/123` with the wrong method is not). Check `GrpcServer` for a way to know the request was not accepted. If there is no such signal, match method plus the template in the route before calling `server.handle`. The generated options already carry the method and the path. The prefix logic in the recorder (cut at `{`) is a heuristic and will stay wrong for multi-segment templates.
8. **Tests.** Extend `integration-tests/grpc-transcoding`: server-streaming with `Accept: text/event-stream`, `application/x-ndjson`, and default JSON array; a GET with no `Content-Type`; client-streaming annotation ignored; `quarkus.grpc.server.transcoding=false` returns the route to normal HTTP. Add a native-image smoke test once reflection is registered. The existing unary IT is the regression net.

SSE and the browser: `EventSource` is GET-only and cannot set headers. A server-streaming RPC mapped to GET can be consumed with `EventSource` if the response is `text/event-stream`. A POST mapping cannot. The generated client in Phase 3 should use `fetch()` and read the body as a stream, and only use `EventSource` when the rule is GET. Document that a gRPC error after the first chunk is not visible on the JSON-array framing (Vert.x documents this).

Registration order (`callHandler` then `bridge.bind`) must keep both the protobuf method and the transcoding method. The existing IT calls both. Run it after the cardinality change. If `bind` overwrites the transcoding handler, register transcoding after `bind`.

`HttpMethod.valueOf` in the mustache is correct for GET/POST/PUT/PATCH/DELETE. Custom verbs (`custom.kind`) need a test; Vert.x `HttpMethod.valueOf` accepts unknown names, but the router and security matchers may not.

Security: transcoding is ordinary HTTP, so HTTP permissions (`@PermissionsAllowed`, path-based policies) apply when the service is on the HTTP router. On the main router only the copied authentication and authorization handlers run, and only if `isGrpcTranscoding` is true. Proactive auth and `quarkus.http.auth` mechanisms then work. gRPC `ServerInterceptor`s still run, because the bridge invokes the grpc-java call. Test both a CDI interceptor and an HTTP policy on a transcoded GET. Do not assume they are the same identity path.

Native image, beyond reflection: `vertx-grpc-transcoding` must be reachable from the runtime artifact (PR 56539 already adds the dependency). Register the resource for `google/api/annotations.proto` only if protoc needs it at build time. Runtime does not parse proto files.

## Phase 3 — Browser fetch client

Generate one ES module per service (`<package>.<Service>.js` and `.d.ts`), `index.js` / `index.d.ts`, and `types.d.ts`. No npm package, no bundler, no protobuf library. The JavaScript wraps the HTTP/JSON mapping from Phase 2. It is not a grpc-web client. Do not emit `client.ts` or a flat `client.js`. A `<script type="module">` import needs JavaScript, and `types.d.ts` is what TypeScript reads. There is no `types.js`: the functions do not mention the type names at runtime.

Where it is generated:

- Emit it from `GrpcCodeGen.trigger`, next to the Java generation, so `CodeGenWatcher` regenerates it when any `.proto` changes. Returning true from `trigger` already participates in the dev-mode restart. Do not add a second watcher.
- The protoc plugin writes the pair into the codegen work directory (`target/quarkus-grpc-web`). `WebClientPublisher` then copies them into the compiled resource output, `target/classes/META-INF/resources/<path>` on Maven (the module resource output directory, so Gradle uses its own classes/resources dir). `<path>` comes from `quarkus.grpc.codegen.web-client.path` and defaults to `/grpc/`.
- Those files are normal static resources. `GeneratedStaticResourceBuildItem` is not used. The existing static-resource processor serves them and registers them for the native image.
- A file already in `src/main/resources/META-INF/resources` at the same path wins. The publisher does not write the generated bytes, and it deletes a previous generated classpath copy that still has the header so the user file is the one that is served.
- `quarkus.grpc.codegen.web-client.output-dir`, relative to the project root, copies the same bytes into the source tree. Each file starts with `Generated by Quarkus gRPC — do not edit`. Rewrite only when the content changed. If the file lacks that header, warn and leave it alone. Do not delete output-dir files when the flag is turned off.
- When the flag is false, delete classpath copies that still have the header so a previous build is not served. Leave every other file.
- Dev mode: proto change, codegen, restart, the URL serves the new `client.js`. Verify with a `@QuarkusDevModeTest`.

What it contains, per RPC that has an `HttpRule` and is unary or server-streaming:

- Each service module exports an untyped function named after the RPC. `additional_bindings` are `<method>Binding1`, `<method>Binding2`, in proto order. The service `.d.ts` declares those functions and imports message types from `./types.js`. `index.js` re-exports the service as a namespace (`import { ItemService } from "/grpc/index.js"`). A simple name is kept when it is unique; a clash uses `package_Service` or `package_Message` with `.` replaced by `_`.
- Path parameters substituted into the template. Query parameters for fields that are not path or body. JSON body when `body` is set (`*` sends the message, a field name sends that field).
- Unary: `fetch` with `Accept: application/json`, return `response.json()`.
- Server-streaming: `fetch` with `Accept: text/event-stream`, read `response.body` with `getReader()`, split SSE `data:` lines, `JSON.parse` each. Return an async iterator. Do not use `EventSource` for POST. For a GET rule, an `EventSource` helper is optional and secondary.
- Declarations are TypeScript interfaces from the proto JSON mapping (camelCase field names, as Vert.x JSON transcoding emits). Enums as strings. `bytes` as base64. No `google-protobuf` types. The JavaScript module has no type syntax.
- Calls are same-origin `fetch`. An optional `init` argument is forwarded so the caller can set `credentials`.
- Skip client-streaming and bidi, with a comment in both files naming the RPC.

The generator should read the same `TranscodingContext` the Java stub uses. Do not parse `.proto` a second way. Easiest shape: a new mustache emitted beside the Java, or a small writer called from `MutinyGrpcGenerator` with the service contexts it already built. A separate protoc plugin duplicates the HTTP-rule parser.

Tests: a unit test on the generator with the proto already in `integration-tests/grpc-transcoding`, asserting the function URLs and the SSE reader. A dev-mode test for regeneration. No browser harness required for the generator.

Risks:

- JSON names must match Vert.x, not the proto field name, when `json_name` is set. Cover one field.
- `fetch` credentials and CORS are the caller's problem. Document `credentials: 'include'` and the Phase 1 CORS properties. Do not bake cookies in.
- The static resource is public. It describes the API. That is acceptable. Do not put it behind auth by default, or the browser cannot load it.
- Gradle and Maven both go through `GrpcCodeGen`. Keep the feature there, not in a Maven-only plugin.

## Phase 4 — tests, guide, blog

Fold tests into the phase that needs them. A final PR only for documentation will rot. Concretely:

- Phase 1 PR carries the grpc-web routing tests and a short guide section, and deletes or rewrites the `use-separate-server` material so the guide matches the Vert.x 5 server.
- Phase 2 PR carries the streaming and content-type tests in `integration-tests/grpc-transcoding`, plus a native smoke test.
- Phase 3 PR carries the generator test, the dev-mode reload test, and a guide section that shows proto, annotation, `fetch`, and the URL of `client.js`.
- The blog post is not this repository. `quarkusio.github.io` is a separate repo. Write it after the three PRs merge, from the guide, with one unary call and one SSE call. Do not block the code PRs on the blog.

Integration tests worth having, and not already in 56539:

- HTTP/1.1 grpc-web and grpc-web-text, flag on and off.
- CORS preflight on the default router and on a non-default `quarkus.http.root-path`.
- Transcoded GET with no `Content-Type`.
- Server-streaming via `Accept: text/event-stream` (and one NDJSON assertion).
- `transcoding=false` does not swallow the path.
- Security: anonymous transcoded call rejected when a policy requires authentication; same for grpc-web.
- Dev mode: change the proto path, assert the served TypeScript contains the new path.

## Suggested PR order

1. **gRPC-Web gate.** Phase 1. Independent of 56539. Small, and it corrects the HTTPS-vs-cleartext story. Includes the guide fix for the removed separate server.
2. **Finish 56539** (this rebased branch, without this proposal file). Unary transcoding. Land it before extending it.
3. **Transcoding follow-up.** Cardinality, client-streaming skip, content-type, reflection, failure handler, streaming tests, kill switch. This is the real Phase 2.
4. **TypeScript client.** Phase 3, after 3 so the generated URLs match the cardinality and the rules we actually support.
5. **Blog**, in the website repo, after 1–4.

Do not combine 1 and 3. They fail differently, and 1 is useful to people who already have a grpc-web client and do not want JSON.

## Open questions

- Does `GrpcIoServer.handle` report "not my request" so the router can `next()`, or must Quarkus match the template itself? Decide this in the Phase 2 PR before tightening `matchesTranscodingPath`. The current prefix test is known to be a heuristic (`GrpcTranscodingPathMatchTest` documents the cases it does handle).
- Vert.x still marks transcoding as tech preview in the 5.2.4 doc ("tech preview in Vert.x 5.0 until the API becomes stable"). Ship it behind the annotation plus the kill switch, and say "preview" in the guide until Vert.x drops that note.
- `Content-Type` equality and the null-header NPE should be reported to vertx-grpc. The Quarkus workaround is normalization in the route.
- Custom HTTP verbs and `HttpMethod.valueOf` need one test before we document them.
- Whether `ServerBuilderCustomizer` runs before or after the grpc-web flag. Recommend after, so `quarkus.grpc.server.grpc-web=false` cannot be undone by accident.
