package com.jobseeker.ai;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.BadRequestException;
import com.anthropic.errors.NotFoundException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaUsage;
import com.anthropic.models.beta.messages.BetaUserLocation;
import com.anthropic.models.beta.messages.BetaWebSearchTool20260318;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.jobseeker.common.Texts;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

class AnthropicAiClient extends MeteredAiClient {
    private static final long MAX_OUTPUT_TOKENS = 16_000;
    private static final int MAX_CONTINUATIONS = 4;

    private volatile AnthropicClient client;

    AnthropicAiClient(AiSetup setup, Meter meter, Duration timeout) {
        super(setup, meter, timeout);
    }

    @Override
    public <T> T structured(String system, String user, Class<T> type) {
        return call("structured:" + type.getSimpleName(), () -> {
            var params = base(system)
                    .addUserMessage(user)
                    .outputConfig(type, BetaOutputConfig.Effort.of(config.effort().name().toLowerCase()))
                    .build();
            // One resend: the API can end with schema_enforcement_failed, and a second attempt may succeed.
            for (int attempt = 0; ; attempt++) {
                var response = client().beta().messages().create(params);
                record(response.usage());
                BetaStopReason stop = response.stopReason().orElse(null);
                if (BetaStopReason.END_TURN.equals(stop)) {
                    return response.content().stream().flatMap(b -> b.text().stream()).reduce((a, b) -> b)
                            .map(t -> t.text())
                            .orElseThrow(() -> new AiUnavailableException("Claude returned no answer"));
                }
                if (attempt > 0 || BetaStopReason.REFUSAL.equals(stop) || BetaStopReason.MAX_TOKENS.equals(stop)) {
                    throw new AiUnavailableException("Claude stopped without a usable answer (" + stop + ")");
                }
            }
        });
    }

    @Override
    public Research research(String system, String user) {
        return call("research", () -> {
            MessageCreateParams.Builder params = base(system)
                    .outputConfig(BetaOutputConfig.builder()
                            .effort(BetaOutputConfig.Effort.of(config.effort().name().toLowerCase())).build())
                    .addTool(BetaWebSearchTool20260318.builder()
                            .maxUses(config.maxWebSearchesPerRequest())
                            .userLocation(BetaUserLocation.builder().country("IN").timezone("Asia/Kolkata").build())
                            .build())
                    .addUserMessage(user);
            StringBuilder notes = new StringBuilder();
            Map<String, Source> sources = new LinkedHashMap<>();
            for (int i = 0; i <= MAX_CONTINUATIONS; i++) {
                BetaMessage response = client().beta().messages().create(params.build());
                record(response.usage());
                response.content().forEach(block -> {
                    block.text().ifPresent(t -> notes.append(t.text()));
                    block.webSearchToolResult().flatMap(r -> r.content().resultBlocks()).ifPresent(found -> found.forEach(
                            hit -> Texts.safeUrl(hit.url()).ifPresent(url -> sources.putIfAbsent(url, new Source(hit.title(), url)))));
                });
                BetaStopReason stop = response.stopReason().orElse(null);
                if (BetaStopReason.END_TURN.equals(stop)) return new Research(notes.toString(), List.copyOf(sources.values()));
                if (!BetaStopReason.PAUSE_TURN.equals(stop)) {
                    throw new AiUnavailableException("Web research stopped early (" + stop + ")");
                }
                params.addMessage(response);
                response.container().ifPresent(c -> params.container(c.id()));
            }
            throw new AiUnavailableException("Web research did not finish");
        });
    }

    private MessageCreateParams.Builder base(String system) {
        return MessageCreateParams.builder()
                .model(config.model())
                .maxTokens(MAX_OUTPUT_TOKENS)
                .system(GROUND_RULES + "\n" + system)
                // If a safety classifier declines, the API retries on its default fallback model.
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacksDefault();
    }

    private void record(BetaUsage usage) {
        record(usage.inputTokens() + usage.cacheReadInputTokens().orElse(0L) + usage.cacheCreationInputTokens().orElse(0L),
                usage.outputTokens(), usage.serverToolUse().map(u -> u.webSearchRequests()).orElse(0L));
    }

    @Override
    protected String reason(RuntimeException e) {
        return switch (e) {
            case UnauthorizedException x -> "rejected the credentials";
            case PermissionDeniedException x -> "rejected the credentials";
            case RateLimitException x -> "reports that the rate limit was reached";
            case NotFoundException x -> "does not offer this model to your account";
            case BadRequestException x when String.valueOf(x.getMessage()).contains("credit balance") -> "reports that your credit is used up";
            case AnthropicServiceException x -> "returned HTTP " + x.statusCode();
            case AnthropicException x -> "could not be reached or its answer could not be read";
            case IllegalStateException x -> "is not set up correctly";
            case IllegalArgumentException x -> "is not set up correctly";
            default -> throw e;
        };
    }

    private AnthropicClient client() {
        AnthropicClient c = client;
        if (c == null) {
            synchronized (this) {
                if (client == null) {
                    var builder = key == null ? AnthropicOkHttpClient.builder().fromEnv() : AnthropicOkHttpClient.builder().apiKey(key);
                    if (timeout != null) builder.timeout(timeout).maxRetries(0);
                    Optional.ofNullable(Texts.blankToNull(config.baseUrl())).ifPresent(builder::baseUrl);
                    client = builder.build();
                }
                c = client;
            }
        }
        return c;
    }
}
