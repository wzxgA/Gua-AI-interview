package com.aims.ai.config;

import static org.junit.jupiter.api.Assertions.*;

import com.aims.ai.advisor.LoggingAdvisor;
import com.aims.ai.advisor.RetryAdvisor;
import com.aims.ai.advisor.TokenMeterAdvisor;
import com.aims.ai.facade.DefaultAiChatFacade;
import com.aims.ai.router.ModelRouter;
import com.aims.ai.router.ModelTier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 实际 HTTP 请求回归：null 不能只在请求层覆盖，否则会继承档位默认值。 */
class ResumeOutputLimitTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<JsonNode> requests = new ArrayList<>();
    private HttpServer server;
    private ModelRouter router;
    private DefaultAiChatFacade facade;
    private boolean failPrimary;
    private boolean malformedOnce;

    public record Contact(String name) {}

    @BeforeEach
    void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    requests.add(mapper.readTree(exchange.getRequestBody()));
                    boolean failure =
                            failPrimary
                                    && exchange.getRequestURI().getPath().startsWith("/primary/");
                    String content =
                            malformedOnce && requests.size() == 1
                                    ? "{\"name\":\""
                                    : "{\"name\":\"Test\"}";
                    String body =
                            failure
                                    ? "{\"error\":{\"message\":\"test failure\"}}"
                                    : mapper.writeValueAsString(
                                            Map.of(
                                                    "id",
                                                    "test",
                                                    "object",
                                                    "chat.completion",
                                                    "created",
                                                    1,
                                                    "model",
                                                    "test-model",
                                                    "choices",
                                                    List.of(
                                                            Map.of(
                                                                    "index",
                                                                    0,
                                                                    "message",
                                                                    Map.of(
                                                                            "role",
                                                                            "assistant",
                                                                            "content",
                                                                            content),
                                                                    "finish_reason",
                                                                    "stop")),
                                                    "usage",
                                                    Map.of(
                                                            "prompt_tokens",
                                                            1,
                                                            "completion_tokens",
                                                            1,
                                                            "total_tokens",
                                                            2)));
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(failure ? 401 : 200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
        server.start();
        var properties = properties(1024);
        var registry = new SimpleMeterRegistry();
        var factory =
                new ModelHandleFactory(
                        new LoggingAdvisor(),
                        new TokenMeterAdvisor(registry, properties),
                        new RetryAdvisor(0, Duration.ZERO));
        router =
                new ModelRouter(
                        factory,
                        factory.buildHandles(properties, factory.buildApis(properties)),
                        ModelTier.ECONOMY,
                        registry);
        facade = new DefaultAiChatFacade(router, null);
    }

    private AiModelProperties properties(int maxTokens) {
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        return new AiModelProperties(
                ModelTier.ECONOMY,
                Map.of(
                        "primary",
                        new AiModelProperties.ProviderConfig(
                                base + "/primary", "test-key", null, 2),
                        "backup",
                        new AiModelProperties.ProviderConfig(
                                base + "/backup", "test-key", null, 2)),
                Map.of(
                        ModelTier.ECONOMY,
                        new AiModelProperties.TierConfig(
                                "primary",
                                "test-model",
                                0.2,
                                maxTokens,
                                null,
                                "backup:test-backup",
                                "disabled",
                                null)),
                Map.of(),
                null);
    }

    @AfterEach
    void cleanup() {
        if (server != null) server.stop(0);
    }

    @Test
    void resumeOmitsLimitWhileOrdinaryCallsKeepIt() {
        assertEquals(
                "Test",
                facade.callForEntityWithoutOutputLimit(
                                ModelTier.ECONOMY, "test", "test", Contact.class)
                        .name());
        assertUncapped(requests.get(0));
        facade.callForEntity(ModelTier.ECONOMY, "test", "test", Contact.class);
        assertEquals(1024, requests.get(1).path("max_tokens").asInt());
        assertEquals("disabled", requests.get(0).path("thinking").path("type").asText());
    }

    @Test
    void parsingRetryAlsoOmitsLimit() {
        malformedOnce = true;
        facade.callForEntityWithoutOutputLimit(ModelTier.ECONOMY, "test", "test", Contact.class);
        assertEquals(2, requests.size());
        requests.forEach(this::assertUncapped);
    }

    @Test
    void fallbackAlsoOmitsLimit() {
        failPrimary = true;
        facade.callForEntityWithoutOutputLimit(ModelTier.ECONOMY, "test", "test", Contact.class);
        assertEquals(2, requests.size());
        requests.forEach(this::assertUncapped);
        assertEquals("test-backup", requests.get(1).path("model").asText());
    }

    @Test
    void hotRefreshDoesNotRestoreResumeLimit() {
        router.refresh(properties(512));
        facade.callForEntityWithoutOutputLimit(ModelTier.ECONOMY, "test", "test", Contact.class);
        facade.callForEntity(ModelTier.ECONOMY, "test", "test", Contact.class);
        assertUncapped(requests.get(0));
        assertEquals(512, requests.get(1).path("max_tokens").asInt());
    }

    private void assertUncapped(JsonNode request) {
        assertFalse(request.has("max_tokens"));
        assertFalse(request.has("max_completion_tokens"));
    }
}
