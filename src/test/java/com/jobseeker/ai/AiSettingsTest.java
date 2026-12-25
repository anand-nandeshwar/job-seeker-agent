package com.jobseeker.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobseeker.TestSupport;
import com.jobseeker.ai.AiSettings.KeyChange;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.config.AgentProperties;
import com.jobseeker.config.AgentProperties.AiMode;
import com.jobseeker.config.AgentProperties.Provider;
import com.jobseeker.config.SettingStore;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class AiSettingsTest {
    private static final String CLAUDE_KEY = "sk-ant-test-000000000000-abcd";
    private static final String OPENAI_KEY = "sk-test-0000000000000000-wxyz";
    private static final String CLAUDE = "CLAUDE:claude-opus-5-6";
    private static final String OPENAI = "OPENAI:gpt-6.2-sol";

    private final Map<String, String> saved = new HashMap<>();
    private final MockEnvironment environment = new MockEnvironment();

    private AiSettings settings(AgentProperties p) {
        return new AiSettings(new SettingStore(null) {
            @Override
            public Optional<String> get(String name) {
                return Optional.ofNullable(saved.get(name));
            }

            @Override
            public void put(String name, String value) {
                saved.put(name, value);
            }

            @Override
            public void remove(String name) {
                saved.remove(name);
            }
        }, p, environment);
    }

    private AiSettings settings() {
        return settings(TestSupport.properties(AiMode.AUTO, "", 1000));
    }

    private static Map<Provider, KeyChange> keys(String claude, String openai) {
        return Map.of(Provider.CLAUDE, new KeyChange(claude, false), Provider.OPENAI, new KeyChange(openai, false));
    }

    @Test
    void takesEffectAtOnceAndSurvivesARestart() {
        AiSettings s = settings();
        assertThat(s.setup().enabled()).isFalse();
        s.save(true, OPENAI, "500,000", keys("", " " + OPENAI_KEY + " "));
        for (AiSettings now : List.of(s, settings())) {
            assertThat(now.setup().enabled()).isTrue();
            assertThat(now.setup().key()).isEqualTo(OPENAI_KEY);
            assertThat(now.setup().config().model()).isEqualTo("gpt-6.2-sol");
            assertThat(now.setup().config().maxTokensPerRun()).isEqualTo(500_000);
        }
        s.save(false, OPENAI, "500000", keys("", ""));
        assertThat(s.setup().enabled()).isFalse();
        assertThat(s.setup().key()).isEqualTo(OPENAI_KEY);
    }

    @Test
    void neverShowsAKey() {
        AiSettings s = settings();
        s.save(true, CLAUDE, "500000", keys(CLAUDE_KEY, OPENAI_KEY));
        assertThat(s.overview().toString()).doesNotContain(CLAUDE_KEY).doesNotContain(OPENAI_KEY).contains("abcd").contains("wxyz");
        assertThat(s.setup().toString()).doesNotContain(CLAUDE_KEY);
        assertThat(new KeyChange(CLAUDE_KEY, false).toString()).doesNotContain(CLAUDE_KEY);
    }

    @Test
    void aMistakeSavesNothing() {
        AiSettings s = settings();
        assertThatThrownBy(() -> s.save(true, CLAUDE, "500000", keys("", ""))).isInstanceOf(UserFacingException.class).hasMessageContaining("needs an API key for Claude");
        assertThatThrownBy(() -> s.save(true, CLAUDE, "500000", keys(OPENAI_KEY, ""))).hasMessageContaining("another provider");
        assertThatThrownBy(() -> s.save(true, OPENAI, "500000", keys("", CLAUDE_KEY))).hasMessageContaining("another provider");
        assertThatThrownBy(() -> s.save(true, CLAUDE, "500000", keys("sk-ant-short", ""))).hasMessageContaining("complete");
        assertThatThrownBy(() -> s.save(true, CLAUDE, "lots", keys(CLAUDE_KEY, ""))).hasMessageContaining("token limit");
        assertThatThrownBy(() -> s.save(true, "CLAUDE:other", "500000", keys(CLAUDE_KEY, ""))).hasMessageContaining("model");
        assertThat(saved).isEmpty();
    }

    @Test
    void removesAKeyOnlyWhenAiCanDoWithoutIt() {
        AiSettings s = settings();
        s.save(true, CLAUDE, "500000", keys(CLAUDE_KEY, ""));
        Map<Provider, KeyChange> remove = Map.of(Provider.CLAUDE, new KeyChange("", true));
        assertThatThrownBy(() -> s.save(true, CLAUDE, "500000", remove)).hasMessageContaining("needs an API key");
        assertThat(s.setup().key()).isEqualTo(CLAUDE_KEY);
        s.save(false, CLAUDE, "500000", remove);
        assertThat(s.setup().key()).isNull();
        assertThat(saved.toString()).doesNotContain(CLAUDE_KEY);
    }

    @Test
    void environmentKeyComesFirst() {
        environment.setProperty("ANTHROPIC_API_KEY", "from-environment");
        AiSettings s = settings();
        assertThat(s.setup().enabled()).isTrue();
        s.save(true, CLAUDE, "500000", keys(CLAUDE_KEY, ""));
        assertThat(s.setup().key()).as("left to the library").isNull();
        assertThat(s.overview().keys().getFirst().variable()).isEqualTo("ANTHROPIC_API_KEY");
    }

    @Test
    void aCustomAddressNeverGetsTheOtherProvidersKey() {
        AiSettings s = settings(TestSupport.properties(AiMode.AUTO, "https://proxy.example", 1000));
        s.save(true, OPENAI, "500000", keys("", OPENAI_KEY));
        assertThat(s.setup().config().baseUrl()).isEmpty();
        s.save(true, CLAUDE, "500000", keys(CLAUDE_KEY, ""));
        assertThat(s.setup().config().baseUrl()).isEqualTo("https://proxy.example");
    }

    @Test
    void testsTheSavedKeyAndUsesANewOneWithoutARestart() throws Exception {
        List<String> used = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            x.getRequestBody().readAllBytes();
            String key = x.getRequestHeaders().getFirst("Authorization").replace("Bearer ", "");
            used.add(key);
            boolean good = key.endsWith("good");
            byte[] body = (good ? "{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-opus-5-6\",\"content\":[{\"type\":\"text\",\"text\":\"{\\\"ok\\\":true}\",\"citations\":null}],"
                    + "\"stop_reason\":\"end_turn\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":9000,\"output_tokens\":2000}}"
                    : "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid key\"}}").getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("content-type", "application/json");
            x.sendResponseHeaders(good ? 200 : 401, body.length);
            x.getResponseBody().write(body);
            x.close();
        });
        server.start();
        try {
            AiSettings s = settings(TestSupport.properties(AiMode.AUTO, "http://127.0.0.1:" + server.getAddress().getPort(), 1000));
            SwitchingAiClient ai = new SwitchingAiClient(s);
            String bad = "sk-ant-test-000000000000-bad";
            String good = "sk-ant-test-000000000000-good";
            s.save(true, CLAUDE, "10000", keys(bad, ""));
            assertThatThrownBy(ai::test).isInstanceOf(AiUnavailableException.class).hasMessage("Claude rejected the credentials");
            s.save(true, CLAUDE, "10000", keys(good, ""));
            assertThatCode(ai::test).doesNotThrowAnyException();
            assertThat(ai.usage().inputTokens()).isZero();
            ai.structured("s", "u", SwitchingAiClient.Probe.class);
            assertThat(used).containsExactly(bad, good, good);
            // Changing the limit mid-run must not forget what was already used.
            s.save(true, CLAUDE, "10,001", keys("", ""));
            assertThatThrownBy(() -> ai.structured("s", "u", SwitchingAiClient.Probe.class)).hasMessageContaining("token limit");
            s.save(false, CLAUDE, "10001", keys("", ""));
            assertThat(ai.enabled()).isFalse();
            assertThatCode(ai::test).doesNotThrowAnyException();
        } finally {
            server.stop(0);
        }
    }
}
