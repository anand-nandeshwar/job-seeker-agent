package com.jobseeker.ai;

import com.jobseeker.common.Texts;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.errors.NotFoundException;
import com.openai.errors.OpenAIException;
import com.openai.errors.OpenAIServiceException;
import com.openai.errors.PermissionDeniedException;
import com.openai.errors.RateLimitException;
import com.openai.errors.UnauthorizedException;
import com.openai.models.Reasoning;
import com.openai.models.ReasoningEffort;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseIncludable;
import com.openai.models.responses.ResponseStatus;
import com.openai.models.responses.ResponseUsage;
import com.openai.models.responses.WebSearchTool;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** OpenAI's Responses API. */
class OpenAiClient extends MeteredAiClient {
    /** Includes the model's own reasoning. */
    private static final long MAX_OUTPUT_TOKENS = 32_000;
    /** OpenAI marks the links it cites; without the mark they match the pages the search returned. */
    private static final String LINK_MARK = "[?&]utm_source=openai(?![\\w&])";

    private OpenAIClient client;

    OpenAiClient(AiSetup setup, Meter meter, Duration timeout) {
        super(setup, meter, timeout);
    }

    @Override
    public <T> T structured(String system, String user, Class<T> type) {
        return call("structured:" + type.getSimpleName(), () -> {
            var response = client().responses().create(base(system, user).text(type).build());
            record(response.usage(), 0);
            ResponseStatus status = response.status().orElse(null);
            if (!ResponseStatus.COMPLETED.equals(status)) {
                throw new AiUnavailableException(name() + " stopped without a usable answer (" + status + ")");
            }
            // A refusal is a completed response without output text.
            return response.outputOrThrow().stream().flatMap(i -> i.message().stream())
                    .flatMap(m -> m.contentOrThrow().stream()).flatMap(c -> c.outputText().stream())
                    .reduce((a, b) -> b).orElseThrow(() -> new AiUnavailableException(name() + " declined to answer"));
        });
    }

    @Override
    public Research research(String system, String user) {
        return call("research", () -> {
            Response response = client().responses().create(base(system, user)
                    .addTool(WebSearchTool.builder().type(WebSearchTool.Type.WEB_SEARCH)
                            .userLocation(WebSearchTool.UserLocation.builder().type(WebSearchTool.UserLocation.Type.APPROXIMATE)
                                    .country("IN").timezone("Asia/Kolkata").build())
                            .build())
                    .maxToolCalls(config.maxWebSearchesPerRequest())
                    .addInclude(ResponseIncludable.WEB_SEARCH_CALL_ACTION_SOURCES)
                    .build());
            StringBuilder notes = new StringBuilder();
            Map<String, Source> sources = new LinkedHashMap<>();
            long[] searches = {0};
            response.output().orElse(List.of()).forEach(item -> {
                item.message().ifPresent(m -> m.contentOrThrow().forEach(c -> c.outputText().ifPresent(t -> {
                    notes.append(t.textOrThrow());
                    t.annotations().orElse(List.of()).forEach(a -> a.urlCitation()
                            .ifPresent(u -> add(sources, u.title().orElse(null), u.url().orElse(null))));
                })));
                item.webSearchCall().flatMap(w -> w.action()).ifPresent(action -> {
                    action.search().ifPresent(s -> {
                        searches[0]++;
                        s.sources().orElse(List.of()).forEach(page -> add(sources, null, page.url().orElse(null)));
                    });
                    action.openPage().ifPresent(p -> add(sources, null, p.url().orElse(null)));
                });
            });
            record(response.usage(), searches[0]);
            ResponseStatus status = response.status().orElse(null);
            if (!ResponseStatus.COMPLETED.equals(status) || notes.isEmpty()) {
                throw new AiUnavailableException("Web research stopped early (" + status + ")");
            }
            return new Research(notes.toString().replaceAll(LINK_MARK, ""), List.copyOf(sources.values()));
        });
    }

    /** A cited page comes with a title, a page that was only read does not. */
    private static void add(Map<String, Source> sources, String title, String url) {
        Texts.safeUrl(url).map(u -> u.replaceAll(LINK_MARK, "")).ifPresent(u -> {
            if (Texts.blank(title)) sources.putIfAbsent(u, new Source(u, u));
            else sources.put(u, new Source(title, u));
        });
    }

    private ResponseCreateParams.Builder base(String system, String user) {
        return ResponseCreateParams.builder()
                .model(config.model())
                .maxOutputTokens(MAX_OUTPUT_TOKENS)
                .reasoning(Reasoning.builder().effort(ReasoningEffort.of(config.effort().name().toLowerCase())).build())
                // OpenAI otherwise keeps responses for later retrieval, and these hold resume text.
                .store(false)
                .instructions(GROUND_RULES + "\n" + system)
                .input(user);
    }

    private void record(Optional<ResponseUsage> usage, long searches) {
        record(usage.flatMap(ResponseUsage::inputTokens).orElse(0L), usage.flatMap(ResponseUsage::outputTokens).orElse(0L), searches);
    }

    @Override
    protected String reason(RuntimeException e) {
        return switch (e) {
            case UnauthorizedException x -> "rejected the credentials";
            case PermissionDeniedException x -> "rejected the credentials";
            case RateLimitException x -> "reports that the rate limit or the credit is used up";
            case NotFoundException x -> "does not offer this model to your account";
            case OpenAIServiceException x -> "returned HTTP " + x.statusCode();
            case OpenAIException x -> "could not be reached or its answer could not be read";
            case IllegalStateException x -> "is not set up correctly";
            case IllegalArgumentException x -> "is not set up correctly";
            default -> throw e;
        };
    }

    private synchronized OpenAIClient client() {
        if (client == null) {
            var builder = key == null ? OpenAIOkHttpClient.builder().fromEnv() : OpenAIOkHttpClient.builder().apiKey(key);
            if (timeout != null) builder.timeout(timeout).maxRetries(0);
            Optional.ofNullable(Texts.blankToNull(config.baseUrl())).ifPresent(builder::baseUrl);
            client = builder.build();
        }
        return client;
    }
}
