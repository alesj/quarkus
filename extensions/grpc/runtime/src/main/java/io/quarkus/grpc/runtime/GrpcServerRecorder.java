package io.quarkus.grpc.runtime;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.util.TypeLiteral;

import org.jboss.logging.Logger;

import grpc.health.v1.HealthOuterClass;
import io.grpc.BindableService;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.ServerServiceDefinition;
import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.arc.Subclass;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.grpc.api.ServerBuilderCustomizer;
import io.quarkus.grpc.auth.GrpcSecurityInterceptor;
import io.quarkus.grpc.reflection.service.ReflectionServiceV1;
import io.quarkus.grpc.reflection.service.ReflectionServiceV1alpha;
import io.quarkus.grpc.runtime.config.GrpcConfiguration;
import io.quarkus.grpc.runtime.config.GrpcServerConfiguration;
import io.quarkus.grpc.runtime.devmode.DevModeInterceptor;
import io.quarkus.grpc.runtime.health.GrpcHealthStorage;
import io.quarkus.grpc.runtime.supports.CompressionInterceptor;
import io.quarkus.grpc.runtime.supports.blocking.BlockingServerInterceptor;
import io.quarkus.runtime.LaunchMode;
import io.quarkus.runtime.RuntimeValue;
import io.quarkus.runtime.ShutdownContext;
import io.quarkus.runtime.annotations.Recorder;
import io.quarkus.vertx.http.runtime.QuarkusErrorHandler;
import io.quarkus.vertx.http.runtime.VertxHttpConfig;
import io.quarkus.vertx.http.runtime.cors.CORSConfig;
import io.quarkus.vertx.http.runtime.cors.CORSFilter;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticator;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.quarkus.vertx.http.runtime.security.SecurityHandlerPriorities;
import io.quarkus.virtual.threads.VirtualThreadsRecorder;
import io.vertx.core.Context;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpVersion;
import io.vertx.ext.web.Route;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.grpc.common.GrpcMessageDecoder;
import io.vertx.grpc.common.GrpcMessageEncoder;
import io.vertx.grpc.common.ServiceMethod;
import io.vertx.grpc.server.GrpcProtocol;
import io.vertx.grpc.server.GrpcServerOptions;
import io.vertx.grpc.server.GrpcServerRequest;
import io.vertx.grpc.transcoding.TranscodingServiceMethod;
import io.vertx.grpcio.server.GrpcIoServer;
import io.vertx.grpcio.server.GrpcIoServiceBridge;

@Recorder
public class GrpcServerRecorder {
    private static final Logger LOGGER = Logger.getLogger(GrpcServerRecorder.class.getName());

    private static volatile List<GrpcServiceDefinition> services = Collections.emptyList();

    private static final Pattern GRPC_CONTENT_TYPE = Pattern.compile("^application/grpc.*");
    private static final String GRPC_WEB_CONTENT_TYPE_PREFIX = "application/grpc-web";
    private final RuntimeValue<GrpcConfiguration> runtimeConfig;
    private final RuntimeValue<VertxHttpConfig> httpConfig;

    public GrpcServerRecorder(final RuntimeValue<GrpcConfiguration> runtimeConfig,
            final RuntimeValue<VertxHttpConfig> httpConfig) {
        this.runtimeConfig = runtimeConfig;
        this.httpConfig = httpConfig;
    }

    public static List<GrpcServiceDefinition> getServices() {
        return services;
    }

    public void initializeGrpcServer(boolean hasNoBindableServiceBeans, BeanContainer beanContainer,
            RuntimeValue<Vertx> vertxSupplier,
            RuntimeValue<Router> routerSupplier,
            ShutdownContext shutdown,
            Map<String, List<String>> blockingMethodsPerService,
            Map<String, List<String>> virtualMethodsPerService,
            LaunchMode launchMode, boolean securityPresent, Map<Integer, Handler<RoutingContext>> securityHandlers,
            boolean onMainRouter, Set<String> transcodingClasses) {
        if (hasNoBindableServiceBeans && LaunchMode.current() != LaunchMode.DEVELOPMENT) {
            LOGGER.error("Unable to find beans exposing the `BindableService` interface - not starting the gRPC server");
            return;
        }

        Vertx vertx = vertxSupplier.getValue();
        GrpcServerConfiguration configuration = runtimeConfig.getValue().server();

        buildGrpcServer(vertx, configuration, routerSupplier, shutdown, blockingMethodsPerService, virtualMethodsPerService,
                beanContainer.beanInstance(GrpcContainer.class), launchMode, securityPresent, securityHandlers,
                onMainRouter, transcodingClasses);
    }

    // TODO -- handle XDS
    private void buildGrpcServer(Vertx vertx, GrpcServerConfiguration configuration, RuntimeValue<Router> routerSupplier,
            ShutdownContext shutdown, Map<String, List<String>> blockingMethodsPerService,
            Map<String, List<String>> virtualMethodsPerService,
            GrpcContainer grpcContainer, LaunchMode launchMode, boolean securityPresent,
            Map<Integer, Handler<RoutingContext>> securityHandlers, boolean onMainRouter, Set<String> transcodingClasses) {

        final boolean grpcWeb = configuration.grpcWeb();
        if (!configuration.transcoding()) {
            transcodingClasses = Set.of();
        }
        HashSet<String> transcodingPaths = new HashSet<>();
        List<? extends Class<?>> transcodingClassesLoaded = transcodingClasses.stream().map(name -> {
            try {
                return Thread.currentThread().getContextClassLoader().loadClass(name);
            } catch (ClassNotFoundException e) {
                return null;
            }
        }).filter(Objects::nonNull).toList();

        HashMap<String, List<TranscodingServiceMethod<?, ?>>> transcodingMethodsPerService = new HashMap<>();
        for (Class<?> aClass : transcodingClassesLoaded) {
            for (Field field : aClass.getFields()) {
                try {
                    var transcodingServiceMethod = (TranscodingServiceMethod<?, ?>) field.get(null);
                    var path = transcodingServiceMethod.options().getPath();
                    int delimiter = path.indexOf("{");
                    var prefix = delimiter == -1 ? path : path.substring(0, delimiter);
                    transcodingPaths.add(prefix);
                    transcodingMethodsPerService
                            .computeIfAbsent(transcodingServiceMethod.serviceName().fullyQualifiedName(),
                                    s -> new ArrayList<>())
                            .add(transcodingServiceMethod);
                } catch (IllegalAccessException e) {
                    //wasn't a transcoding method
                }
            }
        }

        GrpcServerOptions options = new GrpcServerOptions();

        List<ServerBuilderCustomizer> serverBuilderCustomizers = Arc.container()
                .select(new TypeLiteral<ServerBuilderCustomizer>() {
                }, Any.Literal.INSTANCE)
                .stream()
                .sorted(Comparator.<ServerBuilderCustomizer, Integer> comparing(ServerBuilderCustomizer::priority))
                .toList();

        serverBuilderCustomizers.forEach(sbc -> sbc.customize(configuration, options));

        if (!configuration.maxInboundMessageSize().isEmpty()) {
            options.setMaxMessageSize(configuration.maxInboundMessageSize().getAsInt());
        }
        // Applied after customizers so quarkus.grpc.server.grpc-web is the source of truth.
        // Vert.x enables WEB and WEB_TEXT by default, including on HTTP/2, which would bypass the routing check.
        if (!grpcWeb) {
            options.removeEnabledProtocol(GrpcProtocol.WEB);
            options.removeEnabledProtocol(GrpcProtocol.WEB_TEXT);
        }
        var server = GrpcIoServer.server(vertx, options);
        List<ServerInterceptor> globalInterceptors = grpcContainer.getSortedGlobalInterceptors();

        if (launchMode == LaunchMode.DEVELOPMENT) {
            // add as last, so they will run first
            globalInterceptors.add(new DevModeInterceptor(Thread.currentThread().getContextClassLoader()));
            // TODO Do we need hot-reload, or is it handled by the HTTP server
        }

        var toBeRegistered = collectServiceDefinitions(grpcContainer.getServices());

        CompressionInterceptor compressionInterceptor = prepareCompressionInterceptor(configuration);

        for (var service : toBeRegistered) {
            ServerServiceDefinition serviceDefinition = serviceWithInterceptors(
                    vertx, grpcContainer, blockingMethodsPerService, virtualMethodsPerService, compressionInterceptor,
                    globalInterceptors, service.definition,
                    launchMode == LaunchMode.DEVELOPMENT);

            String serviceName = service.definition.definition.getServiceDescriptor().getName();

            try {

                GrpcIoServiceBridge bridge = GrpcIoServiceBridge.bridge(serviceDefinition);
                var transcodingMethods = transcodingMethodsPerService.get(serviceName);
                if (transcodingMethods != null) {
                    for (TranscodingServiceMethod method : transcodingMethods) {
                        server.callHandler(method,
                                new MethodCallHandler(method, method.decoder(), method.encoder(),
                                        bridge.handler(method)));
                    }
                }
                bridge.bind(server);
                LOGGER.debugf("Registered gRPC service '%s'", serviceName);

            } catch (IllegalArgumentException e) {
                LOGGER.warnf("gRPC service '%s' does not have a proto service descriptor and cannot be registered"
                        + " with the gRPC server - skipping", serviceName);
            }
        }
        boolean reflectionServiceEnabled = configuration.enableReflectionService() || launchMode == LaunchMode.DEVELOPMENT;

        if (reflectionServiceEnabled) {
            LOGGER.debug("Registering gRPC reflection service");

            List<ServerServiceDefinition> definitions = toBeRegistered.stream()
                    .map(s -> s.definition)
                    .map(def -> serviceWithInterceptors(
                            vertx, grpcContainer, blockingMethodsPerService, virtualMethodsPerService, compressionInterceptor,
                            globalInterceptors, def,
                            launchMode == LaunchMode.DEVELOPMENT))
                    .toList();

            ReflectionServiceV1 reflectionServiceV1 = new ReflectionServiceV1(definitions);
            ReflectionServiceV1alpha reflectionServiceV1alpha = new ReflectionServiceV1alpha(definitions);
            server.addService(reflectionServiceV1).addService(reflectionServiceV1alpha);
        }

        Router router = routerSupplier.getValue();
        if (onMainRouter) {
            // The HTTP CORS filter is installed on the application router. A non-default root path serves gRPC
            // from the main router, which does not inherit that filter.
            installMainRouterCors(router, grpcWeb || configuration.transcoding());
            if (securityPresent) {
                installMainRouterErrorHandler(router, grpcWeb, transcodingPaths);
            }
        }
        if (securityHandlers != null) {
            for (Map.Entry<Integer, Handler<RoutingContext>> e : securityHandlers.entrySet()) {
                Handler<RoutingContext> handler = e.getValue();
                boolean isAuthenticationHandler = e.getKey() == -200;
                Route route = router.route().order(e.getKey()).handler(new Handler<RoutingContext>() {
                    @Override
                    public void handle(RoutingContext ctx) {
                        // Transcoding requests arrive in plain HTTP, so isGrpc(ctx) will return false.
                        // We must hence check isGrpcTranscoding to make sure authentication is not skipped
                        if (!isGrpc(ctx, grpcWeb) && !isGrpcTranscoding(ctx, transcodingPaths)) {
                            ctx.next();
                        } else if (isAuthenticationHandler && ctx.get(HttpAuthenticator.class.getName()) != null) {
                            // this IF branch shouldn't be invoked with current implementation
                            // when gRPC is attached to the main router when the root path is not '/'
                            // because HTTP authenticator and authorizer handlers are not added by default on the main
                            // router; adding it in case someone made changes without consider this use case
                            // so that we prevent repeated authentication
                            ctx.next();
                        } else {
                            if (!Context.isOnEventLoopThread()) {
                                Context capturedVertxContext = Vertx.currentContext();
                                if (capturedVertxContext != null) {
                                    capturedVertxContext.runOnContext(new Handler<Void>() {
                                        @Override
                                        public void handle(Void unused) {
                                            handler.handle(ctx);
                                        }
                                    });
                                    return;
                                }
                            }
                            handler.handle(ctx);
                        }
                    }
                });
                shutdown.addShutdownTask(route::remove); // remove this route at shutdown, this should reset it
            }
        }

        LOGGER.info("Enabling gRPC server");

        Route route = router.route()
                .handler(ctx -> {
                    if (isGrpc(ctx, grpcWeb) || isGrpcTranscoding(ctx, transcodingPaths)) {
                        if (securityPresent) {
                            GrpcSecurityInterceptor.propagateSecurityIdentityWithDuplicatedCtx(ctx);
                        }
                        if (!Context.isOnEventLoopThread()) {
                            Context capturedVertxContext = Vertx.currentContext();
                            if (capturedVertxContext != null) {
                                capturedVertxContext.runOnContext(new Handler<Void>() {
                                    @Override
                                    public void handle(Void unused) {
                                        prepareGrpcWebResponse(ctx);
                                        prepareTranscodingRequest(ctx, transcodingPaths);
                                        routingContextAware(server, ctx);
                                    }
                                });
                                return;
                            }
                        }
                        prepareGrpcWebResponse(ctx);
                        prepareTranscodingRequest(ctx, transcodingPaths);
                        routingContextAware(server, ctx);
                    } else {
                        ctx.next();
                    }
                });
        shutdown.addShutdownTask(route::remove); // remove this route at shutdown, this should reset it

        initHealthStorage();
    }

    /**
     * gRPC-Web over HTTP/1.1 writes the first message before Vert.x marks the response chunked.
     * That write is dropped. Marking the response chunked first keeps unary and the first stream message.
     */
    private static void prepareGrpcWebResponse(RoutingContext context) {
        HttpServerRequest request = context.request();
        HttpVersion version = request.version();
        if (!HttpVersion.HTTP_1_0.equals(version) && !HttpVersion.HTTP_1_1.equals(version)) {
            return;
        }
        String header = request.getHeader("content-type");
        if (header != null && header.toLowerCase(Locale.ROOT).contains("grpc-web")) {
            context.response().setChunked(true);
        }
    }

    /**
     * Vert.x transcoding compares {@code Content-Type} with {@code application/json} using string equality and
     * throws when the header is missing. A browser {@code fetch()} GET usually omits it.
     */
    private static void prepareTranscodingRequest(RoutingContext context, Set<String> transcodingPaths) {
        if (!isGrpcTranscoding(context, transcodingPaths)) {
            return;
        }
        String header = context.request().getHeader(io.vertx.core.http.HttpHeaders.CONTENT_TYPE);
        if (header == null || header.isBlank()) {
            context.request().headers().set(io.vertx.core.http.HttpHeaders.CONTENT_TYPE, "application/json");
            return;
        }
        int parameters = header.indexOf(';');
        if (parameters >= 0 && "application/json".equalsIgnoreCase(header.substring(0, parameters).trim())) {
            context.request().headers().set(io.vertx.core.http.HttpHeaders.CONTENT_TYPE, "application/json");
        }
    }

    private static void routingContextAware(GrpcIoServer server, RoutingContext context) {
        Context currentContext = Vertx.currentContext();
        GrpcContextLocalsProvider.ROUTING_CONTEXT_LOCAL.put(currentContext, context);
        try {
            server.handle(context.request());
        } finally {
            GrpcContextLocalsProvider.ROUTING_CONTEXT_LOCAL.remove(currentContext);
        }
    }

    /**
     * The same predicate the route, the copied security handlers, and the main-router failure handler use.
     * Plain {@code application/grpc} is HTTP/2 only. gRPC-Web content types are admitted on HTTP/1.x only when
     * {@code grpcWeb} is true.
     */
    static boolean isGrpc(HttpVersion version, String contentTypeHeader, boolean grpcWeb) {
        if (contentTypeHeader == null || contentTypeHeader.isBlank()) {
            return false;
        }
        String contentType = contentTypeHeader.toLowerCase(Locale.ROOT);
        int parameters = contentType.indexOf(';');
        if (parameters >= 0) {
            contentType = contentType.substring(0, parameters).trim();
        } else {
            contentType = contentType.trim();
        }
        if (HttpVersion.HTTP_1_0.equals(version) || HttpVersion.HTTP_1_1.equals(version)) {
            if (grpcWeb && contentType.startsWith(GRPC_WEB_CONTENT_TYPE_PREFIX)) {
                return true;
            }
            LOGGER.debugf("Expecting %s, received %s - not a gRPC request", HttpVersion.HTTP_2, version);
            return false;
        }
        return GRPC_CONTENT_TYPE.matcher(contentType).matches();
    }

    private static boolean isGrpc(RoutingContext rc, boolean grpcWeb) {
        HttpServerRequest request = rc.request();
        return isGrpc(request.version(), request.getHeader("content-type"), grpcWeb);
    }

    private void installMainRouterErrorHandler(Router router, boolean grpcWeb, Set<String> transcodingPaths) {
        router.route().last().failureHandler(new Handler<>() {

            private final Handler<RoutingContext> errorHandler = new QuarkusErrorHandler(LaunchMode.current().isDevOrTest(),
                    false, Optional.empty());

            @Override
            public void handle(RoutingContext event) {
                // Same predicate as the gRPC route, so transcoding and gRPC-Web auth failures are handled too.
                if (isGrpc(event, grpcWeb) || isGrpcTranscoding(event, transcodingPaths)) {
                    errorHandler.handle(event);
                }
            }
        });
    }

    private void installMainRouterCors(Router router, boolean enabled) {
        if (!enabled) {
            return;
        }
        CORSConfig cors = httpConfig.getValue().cors();
        if (!cors.enabled()) {
            return;
        }
        router.route().order(-1 * SecurityHandlerPriorities.CORS).handler(new CORSFilter(cors));
    }

    private static boolean isGrpcTranscoding(RoutingContext rc, Set<String> transcodingPaths) {
        String path = HttpSecurityUtils.normalizePath(rc.normalizedPath());
        return matchesTranscodingPath(path, transcodingPaths);
    }

    static boolean matchesTranscodingPath(String path, Set<String> transcodingPaths) {
        return transcodingPaths.stream().anyMatch(prefix -> {
            if (!path.startsWith(prefix)) {
                return false;
            }
            // The prefix either ends on:
            // - '/' if it was built from a parameterized URI such as /vi/items/{id};
            // - An arbitrary character if it wasn't built from a parameterized URI, in which case it is the full URI.
            // We need to check both

            return prefix.endsWith("/") || path.length() == prefix.length();
        });
    }

    private void initHealthStorage() {
        InstanceHandle<GrpcHealthStorage> storageHandle = Arc.container().instance(GrpcHealthStorage.class);
        if (storageHandle.isAvailable()) {
            GrpcHealthStorage storage = storageHandle.get();
            storage.setStatus(GrpcHealthStorage.DEFAULT_SERVICE_NAME,
                    HealthOuterClass.HealthCheckResponse.ServingStatus.SERVING);
            for (GrpcServiceDefinition service : services) {
                storage.setStatus(service.definition.getServiceDescriptor().getName(),
                        HealthOuterClass.HealthCheckResponse.ServingStatus.SERVING);
            }
        }
    }

    private static boolean hasNoServices(Instance<BindableService> services) {
        return services.isUnsatisfied()
                || services.stream().count() == 1
                        && services.get().bindService().getServiceDescriptor().getName().equals("grpc.health.v1.Health");
    }

    record GrpcServiceAndDefinition(BindableService bindable, GrpcServiceDefinition definition) {
    }

    private static List<GrpcServiceAndDefinition> collectServiceDefinitions(Instance<BindableService> services) {
        List<GrpcServiceAndDefinition> results = new ArrayList<>();
        List<GrpcServiceDefinition> definitions = new ArrayList<>();
        for (BindableService service : services) {
            // TODO - This may force a query to port before port being assigned
            ServerServiceDefinition definition = service.bindService();
            GrpcServiceDefinition def = new GrpcServiceDefinition(service, definition);
            definitions.add(def);
            results.add(new GrpcServiceAndDefinition(service, def));
        }

        // Set the last service definitions in use, referenced in the Dev UI
        GrpcServerRecorder.services = definitions;

        return results;
    }

    public static final class GrpcServiceDefinition {

        public final BindableService service;
        public final ServerServiceDefinition definition;

        GrpcServiceDefinition(BindableService service, ServerServiceDefinition definition) {
            this.service = service;
            this.definition = definition;
        }

        public String getImplementationClassName() {
            return getImplementationClassName(service);
        }

        public static String getImplementationClassName(BindableService service) {
            if (service instanceof Subclass) {
                // All intercepted services are represented by a generated subclass
                return service.getClass().getSuperclass().getName();
            }
            return service.getClass().getName();
        }
    }

    public RuntimeValue<ServerInterceptorStorage> initServerInterceptorStorage(
            Map<String, Set<Class<?>>> perServiceInterceptors,
            Set<Class<?>> globalInterceptors) {
        return new RuntimeValue<>(new ServerInterceptorStorage(perServiceInterceptors, globalInterceptors));
    }

    /**
     * Compression interceptor if needed, null otherwise
     *
     * @param configuration gRPC server configuration
     * @return interceptor or null
     */
    private CompressionInterceptor prepareCompressionInterceptor(GrpcServerConfiguration configuration) {
        CompressionInterceptor compressionInterceptor = null;
        if (configuration.compression().isPresent()) {
            compressionInterceptor = new CompressionInterceptor(configuration.compression().get());
        }
        return compressionInterceptor;
    }

    private ServerServiceDefinition serviceWithInterceptors(Vertx vertx, GrpcContainer grpcContainer,
            Map<String, List<String>> blockingMethodsPerService,
            Map<String, List<String>> virtualMethodsPerService,
            CompressionInterceptor compressionInterceptor,
            List<ServerInterceptor> globalInterceptors,
            GrpcServiceDefinition service, boolean devMode) {
        List<ServerInterceptor> interceptors = new ArrayList<>();
        if (compressionInterceptor != null) {
            interceptors.add(compressionInterceptor);
        }
        interceptors.addAll(globalInterceptors);
        interceptors.addAll(grpcContainer.getSortedPerServiceInterceptors(service.getImplementationClassName()));

        List<String> list = blockingMethodsPerService.get(service.getImplementationClassName());
        List<String> virtuals = virtualMethodsPerService.get(service.getImplementationClassName());
        if (list != null || virtuals != null) {
            interceptors
                    .add(new BlockingServerInterceptor(vertx, list, virtuals,
                            VirtualThreadsRecorder.getCurrent(), devMode));
        }
        interceptors.sort(Interceptors.INTERCEPTOR_COMPARATOR);
        return ServerInterceptors.intercept(service.definition, interceptors);
    }

    static class MethodCallHandler<Req, Resp> implements Handler<GrpcServerRequest<Req, Resp>> {

        final ServiceMethod<Req, Resp> method;
        final GrpcMessageDecoder<Req> messageDecoder;
        final GrpcMessageEncoder<Resp> messageEncoder;
        final Handler<GrpcServerRequest<Req, Resp>> invoker;

        MethodCallHandler(ServiceMethod<Req, Resp> method, GrpcMessageDecoder<Req> messageDecoder,
                GrpcMessageEncoder<Resp> messageEncoder, Handler<GrpcServerRequest<Req, Resp>> handler) {
            this.method = method;
            this.messageDecoder = messageDecoder;
            this.messageEncoder = messageEncoder;
            this.invoker = handler;
        }

        @Override
        public void handle(GrpcServerRequest<Req, Resp> grpcRequest) {
            try {
                invoker.handle(grpcRequest);
            } catch (Exception e) {
                grpcRequest.response().fail(e);
            }
        }
    }
}
