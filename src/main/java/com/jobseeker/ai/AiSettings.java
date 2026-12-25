package com.jobseeker.ai;

import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.config.AgentProperties;
import com.jobseeker.config.AgentProperties.AiMode;
import com.jobseeker.config.AgentProperties.Provider;
import com.jobseeker.config.SettingStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * How AI is set up now. The Settings page wins over the configuration once it has been saved, except for keys: one set as
 * an environment variable always comes first. Saved keys never leave this package other than to their provider.
 */
@Component
public class AiSettings {
    private static final String NAME = "ai";
    private static final long MIN_LIMIT = 10_000;
    private static final long MAX_LIMIT = 100_000_000;
    /** A model without a graphics card reads one job in minutes, not seconds. */
    private static final int LOCAL_JOBS_PER_RUN = 10;
    private static final Map<Provider, List<String>> VARIABLES = Map.of(
            Provider.CLAUDE, List.of("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN"), Provider.OPENAI, List.of("OPENAI_API_KEY"), Provider.OLLAMA, List.of());
    private static final List<Choice> MODELS = List.of(
            new Choice(Provider.CLAUDE, "claude-opus-5-6", "Claude Opus 5.6 (recommended)"),
            new Choice(Provider.CLAUDE, "claude-sonnet-5-6", "Claude Sonnet 5.6 (costs less)"),
            new Choice(Provider.OPENAI, "gpt-6.2-sol", "GPT-6.2 Sol (recommended)"),
            new Choice(Provider.OPENAI, "gpt-6.3-astra", "GPT-6.3 Astra (stronger, costs more)"),
            new Choice(Provider.OLLAMA, "qwen3.5:4b", "Qwen 3.5 4B (free, runs on this computer)"));

    record Saved(boolean on, Provider provider, String model, long tokenLimit) {}

    public record Choice(Provider provider, String model, String label) {
        public String id() {
            return provider + ":" + model;
        }
    }

    /** What the page may show about a key: where it comes from and its last characters, never the key. */
    public record KeyInfo(Provider provider, String variable, String savedEnding) {
        public String field() {
            return provider.name().toLowerCase(Locale.ROOT) + "Key";
        }
    }

    public record Overview(boolean on, Choice chosen, List<Choice> choices, long tokenLimit, List<KeyInfo> keys) {}

    /** What the user entered for one provider. A blank key keeps the saved one. */
    public record KeyChange(String key, boolean remove) {
        @Override
        public String toString() {
            return "KeyChange[remove=" + remove + "]";
        }
    }

    private final SettingStore store;
    private final AgentProperties.Ai file;
    private final Environment environment;
    private volatile AiSetup cached;

    public AiSettings(SettingStore store, AgentProperties properties, Environment environment) {
        this.store = store;
        this.file = properties.ai();
        this.environment = environment;
    }

    AiSetup setup() {
        AiSetup s = cached;
        return s != null ? s : load();
    }

    private synchronized AiSetup load() {
        if (cached == null) {
            AgentProperties.Ai c = store.get(NAME).map(json -> merged(Json.read(json, Saved.class))).orElse(file);
            String variable = variable(c.provider());
            boolean on = switch (c.mode()) {
                case ON -> true;
                case OFF -> false;
                // Ollama has no key to find, so choosing it is enough.
                case AUTO -> variable != null || c.provider() == Provider.OLLAMA;
            };
            // The library reads credentials in the environment itself, along with related settings such as a proxy address.
            String key = variable == null ? store.get(keyName(c.provider())).orElse(null) : null;
            cached = new AiSetup(c.provider() == Provider.OLLAMA ? local(c) : c, on, key);
        }
        return cached;
    }

    private AgentProperties.Ai merged(Saved s) {
        // A custom address belongs to the provider it was configured for; the other one's key must not go there.
        return new AgentProperties.Ai(s.provider(), s.on() ? AiMode.ON : AiMode.OFF, s.model(), file.effort(),
                s.provider() == file.provider() ? file.baseUrl() : "", s.tokenLimit(), file.maxJobsAnalysedPerRun(),
                file.maxCompaniesResearchedPerRun(), file.maxWebSearchesPerRequest());
    }

    private AgentProperties.Ai local(AgentProperties.Ai c) {
        return new AgentProperties.Ai(c.provider(), c.mode(), c.model(), c.effort(),
                Texts.blank(c.baseUrl()) ? environment.getProperty("OLLAMA_URL", OllamaClient.DEFAULT_URL) : c.baseUrl(), c.maxTokensPerRun(),
                Math.min(c.maxJobsAnalysedPerRun(), LOCAL_JOBS_PER_RUN), c.maxCompaniesResearchedPerRun(), c.maxWebSearchesPerRequest());
    }

    private String ollamaUrl() {
        AgentProperties.Ai c = setup().config();
        if (c.provider() == Provider.OLLAMA) return c.baseUrl();
        return file.provider() == Provider.OLLAMA && !Texts.blank(file.baseUrl()) ? file.baseUrl()
                : environment.getProperty("OLLAMA_URL", OllamaClient.DEFAULT_URL);
    }

    public Overview overview() {
        AiSetup s = setup();
        List<Choice> choices = choices(s);
        Choice chosen = choices.stream().filter(c -> c.provider() == s.config().provider() && c.model().equals(s.config().model())).findFirst().orElseThrow();
        List<KeyInfo> keys = List.of(Provider.CLAUDE, Provider.OPENAI).stream()
                .map(p -> new KeyInfo(p, variable(p), store.get(keyName(p)).map(AiSettings::ending).orElse(null))).toList();
        return new Overview(s.enabled(), chosen, choices, s.config().maxTokensPerRun(), keys);
    }

    /** The offered models, those already downloaded to this computer, and the one in use when it is none of these. */
    private List<Choice> choices(AiSetup s) {
        List<Choice> out = new ArrayList<>(MODELS);
        for (String model : OllamaClient.installed(ollamaUrl())) {
            if (out.stream().noneMatch(c -> c.provider() == Provider.OLLAMA && c.model().equals(model))) {
                out.add(new Choice(Provider.OLLAMA, model, model + " (free, downloaded)"));
            }
        }
        if (out.stream().noneMatch(c -> c.provider() == s.config().provider() && c.model().equals(s.config().model()))) {
            out.add(new Choice(s.config().provider(), s.config().model(), s.config().model() + " (from your configuration)"));
        }
        return out;
    }

    /** Checks everything first, so a mistake saves nothing. */
    public synchronized void save(boolean on, String choice, String tokenLimit, Map<Provider, KeyChange> changes) {
        Choice model = choices(setup()).stream().filter(c -> c.id().equals(choice)).findFirst()
                .orElseThrow(() -> new UserFacingException("Please choose a model from the list."));
        long limit = limit(tokenLimit);
        changes.forEach((provider, change) -> {
            if (!Texts.blank(change.key())) check(provider, change.key().strip());
        });
        if (on && !usable(model.provider(), changes.get(model.provider()))) {
            throw new UserFacingException("AI needs an API key for " + model.provider().label + ". Paste it below, or turn AI off. Nothing was saved.");
        }
        changes.forEach((provider, change) -> {
            if (!Texts.blank(change.key())) store.put(keyName(provider), change.key().strip());
            else if (change.remove()) store.remove(keyName(provider));
        });
        store.put(NAME, Json.write(new Saved(on, model.provider(), model.model(), limit)));
        cached = null;
    }

    private boolean usable(Provider p, KeyChange change) {
        if (p == Provider.OLLAMA || variable(p) != null) return true;
        if (change != null && !Texts.blank(change.key())) return true;
        if ((change == null || !change.remove()) && store.get(keyName(p)).isPresent()) return true;
        // Someone who set "on" in the configuration signs in with `ant auth login`, which needs no key.
        return p == Provider.CLAUDE && file.provider() == p && file.mode() == AiMode.ON;
    }

    private static void check(Provider p, String key) {
        if (key.length() < 20 || key.length() > 400 || !key.chars().allMatch(c -> c > ' ' && c < 127)) {
            throw new UserFacingException("The " + p.label + " key does not look complete. Please copy it again. Nothing was saved.");
        }
        if (key.startsWith("sk-ant-") != (p == Provider.CLAUDE)) {
            throw new UserFacingException("The key in the " + p.label + " field belongs to another provider. Nothing was saved.");
        }
    }

    private static long limit(String text) {
        long n;
        try {
            n = Long.parseLong(text.replaceAll("[,\\s]", ""));
        } catch (NumberFormatException e) {
            n = -1;
        }
        if (n < MIN_LIMIT || n > MAX_LIMIT) throw new UserFacingException("The token limit must be a number from 10,000 to 100,000,000. Nothing was saved.");
        return n;
    }

    private String variable(Provider p) {
        return VARIABLES.get(p).stream().filter(v -> !Texts.blank(environment.getProperty(v))).findFirst().orElse(null);
    }

    private static String keyName(Provider p) {
        return "ai-key-" + p.name().toLowerCase(Locale.ROOT);
    }

    private static String ending(String key) {
        return key.substring(key.length() - 4);
    }
}
