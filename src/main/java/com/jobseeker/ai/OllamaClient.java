package com.jobseeker.ai;

import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.openai.core.ObjectMappers;
import com.openai.models.responses.ResponseCreateParams;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** A free model that Ollama runs on the user's own computer, so no text leaves it. It cannot search the web. */
class OllamaClient extends MeteredAiClient {
    static final String DEFAULT_URL = "http://127.0.0.1:11434";
    /** Ollama's own default is 4,096 on an ordinary computer, and it silently drops the start of a longer prompt. */
    private static final int CONTEXT = 16_384;
    private static final int MAX_OUTPUT_TOKENS = 4_096;
    /** About what fits beside the answer. */
    private static final int MAX_PROMPT_CHARS = 40_000;
    /** Without a graphics card an answer can take many minutes. */
    private static final Duration TIMEOUT = Duration.ofMinutes(15);

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    /** Listing the models happens while a page loads, so it gives up almost at once when Ollama is not there. */
    private static final HttpClient QUICK = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(400)).build();

    OllamaClient(AiSetup setup, Meter meter, Duration timeout) {
        super(setup, meter, timeout);
    }

    @Override
    public boolean searchesWeb() {
        return false;
    }

    @Override
    public <T> T structured(String system, String user, Class<T> type) {
        return call("structured:" + type.getSimpleName(), () -> {
            Object schema = schema(type);
            String instructions = GROUND_RULES + "\n" + system + "\nAnswer with JSON that matches this schema:\n" + Json.write(schema);
            if (instructions.length() + user.length() > MAX_PROMPT_CHARS) {
                throw new AiUnavailableException("This text is too long for the free model");
            }
            JsonNode reply = send(Json.write(Map.of(
                    "model", config.model(),
                    "stream", false,
                    "think", false,
                    "format", schema,
                    "options", Map.of("num_ctx", CONTEXT, "num_predict", MAX_OUTPUT_TOKENS, "temperature", 0),
                    "messages", List.of(Map.of("role", "system", "content", instructions), Map.of("role", "user", "content", user)))));
            record(reply.path("prompt_eval_count").asLong(0), reply.path("eval_count").asLong(0), 0);
            if (!"stop".equals(reply.path("done_reason").asString(""))) {
                throw new AiUnavailableException(name() + " stopped before it finished its answer");
            }
            return Json.read(reply.path("message").path("content").asString(""), type);
        });
    }

    @Override
    public Research research(String system, String user) {
        throw new AiUnavailableException("The free model cannot search the web");
    }

    /** The same schema as OpenAI is sent, so both are held to one description of each answer. */
    private static Object schema(Class<?> type) {
        var format = ResponseCreateParams.builder().model("unused").input("").text(type).build()
                .rawParams().text().orElseThrow().format().orElseThrow().asJsonSchema();
        try {
            return Json.tree(ObjectMappers.jsonMapper().writeValueAsString(format._schema()));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonNode send(String body) {
        try {
            HttpRequest request = HttpRequest.newBuilder(uri(config.baseUrl(), "/api/chat")).timeout(timeout != null ? timeout : TIMEOUT)
                    .header("content-type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                throw new AiUnavailableException("Ollama does not have the model " + config.model() + " yet. Run: ollama pull " + config.model());
            }
            if (response.statusCode() != 200) throw new AiUnavailableException(name() + " returned HTTP " + response.statusCode());
            return Json.tree(response.body());
        } catch (IOException e) {
            throw new AiUnavailableException("Ollama could not be reached or took too long. Check that it is installed and running", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiUnavailableException(name() + " was interrupted", e);
        }
    }

    private static URI uri(String base, String path) {
        String root = Texts.blank(base) ? DEFAULT_URL : base.strip();
        return URI.create(root.replaceAll("/+$", "") + path);
    }

    /** The models already downloaded. Empty when Ollama is not running. Models that run on Ollama's servers are left out. */
    static List<String> installed(String base) {
        try {
            HttpResponse<String> response = QUICK.send(HttpRequest.newBuilder(uri(base, "/api/tags")).timeout(Duration.ofSeconds(2)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return List.of();
            return Json.tree(response.body()).path("models").valueStream().map(m -> m.path("name").asString(""))
                    .filter(n -> !n.isEmpty() && !n.endsWith("cloud") && !n.contains("embed")).sorted().toList();
        } catch (IOException | RuntimeException e) {
            return List.of();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        }
    }

    @Override
    protected String reason(RuntimeException e) {
        return switch (e) {
            case IllegalStateException x -> "is not set up correctly";
            case IllegalArgumentException x -> "is not set up correctly";
            case tools.jackson.core.JacksonException x -> "gave an answer that could not be read";
            default -> throw e;
        };
    }
}
