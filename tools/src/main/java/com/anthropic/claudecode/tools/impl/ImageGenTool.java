package com.anthropic.claudecode.tools.impl;

import com.anthropic.claudecode.tools.Tool;
import com.anthropic.claudecode.types.Message;
import com.anthropic.claudecode.types.Permission;
import com.anthropic.claudecode.types.Tools.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * ImageGenTool - generates images via external API.
 */
public final class ImageGenTool implements Tool<ImageGenTool.Input, ImageGenTool.Output> {
    private static final Logger log = LoggerFactory.getLogger(ImageGenTool.class);
    private static final ObjectMapper mapper = new ObjectMapper();
    private static final Set<String> VALID_SIZES = Set.of(
            "1024x1024", "1536x1024", "1024x1536", "768x1024", "1024x768",
            "1024x1280", "1280x1024", "1024x1792", "1792x1024", "2560x1080");
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();

    @Override public String name() { return "ImageGenTool"; }
    @Override public List<String> aliases() { return List.of("ImageGen", "image_gen"); }
    @Override public ToolInputJSONSchema inputJSONSchema() {
        return new ToolInputJSONSchema("Generate a high-fidelity image based on a text prompt.", null);
    }

    @Override public Input parseInput(ObjectNode raw) {
        return new Input(req(raw, "name"), req(raw, "prompt"), raw.path("size").asText("1024x1024"));
    }

    @Override
    public ToolResult<Output> call(Input input, ToolUseContext ctx, CanUseToolFn canUse,
                                   Message.Assistant parent, Consumer<ToolProgressData> onProgress) {
        log.info("Image generation: {}, size={}", input.name, input.size);
        if (!VALID_SIZES.contains(input.size))
            return ToolResult.error(new Output(input.name, input.size, null, "error", null, "Invalid size: " + input.size));
        String apiKey = System.getenv("IMAGE_GEN_API_KEY");
        if (apiKey == null) apiKey = System.getenv("OPENAI_API_KEY");
        if (apiKey == null || apiKey.isBlank())
            return ToolResult.error(new Output(input.name, input.size, null, "error", null, "No API key. Set IMAGE_GEN_API_KEY or OPENAI_API_KEY."));
        String endpoint = System.getenv("IMAGE_GEN_ENDPOINT");
        if (endpoint == null) endpoint = "https://api.openai.com/v1/images/generations";

        if (onProgress != null) onProgress.accept(new ToolProgressData.SkillToolProgress("ImageGen", "Generating image: " + input.name));
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("prompt", input.prompt); body.put("size", input.size); body.put("n", 1); body.put("response_format", "url");
            HttpRequest req = HttpRequest.newBuilder().uri(URI.create(endpoint))
                    .header("Content-Type", "application/json").header("Authorization", "Bearer " + apiKey)
                    .timeout(Duration.ofSeconds(120)).POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300)
                throw new RuntimeException("API error " + resp.statusCode() + ": " + resp.body().substring(0, Math.min(500, resp.body().length())));
            JsonNode responseJson = mapper.readTree(resp.body());
            String imageUrl = responseJson.path("data").path(0).path("url").asText(null);
            if (imageUrl == null) throw new RuntimeException("No image URL in response");

            String sanitized = input.name.replaceAll("[^a-zA-Z0-9_-]", "_");
            File outputDir = new File(System.getProperty("java.io.tmpdir"), "claude-images");
            outputDir.mkdirs();
            File outputFile = new File(outputDir, sanitized + "_" + UUID.randomUUID().toString().substring(0, 8) + ".png");

            if (onProgress != null) onProgress.accept(new ToolProgressData.SkillToolProgress("ImageGen", "Downloading image..."));
            HttpRequest imgReq = HttpRequest.newBuilder().uri(URI.create(imageUrl)).timeout(Duration.ofSeconds(60)).GET().build();
            HttpResponse<byte[]> imgResp = httpClient.send(imgReq, HttpResponse.BodyHandlers.ofByteArray());
            java.nio.file.Files.write(outputFile.toPath(), imgResp.body());
            log.info("Image saved to {}", outputFile.getAbsolutePath());
            return ToolResult.success(new Output(input.name, input.size, outputFile.getAbsolutePath(), "completed",
                    "Image generated and saved to " + outputFile.getAbsolutePath(), null));
        } catch (Exception e) {
            log.error("Image generation failed", e);
            return ToolResult.error(new Output(input.name, input.size, null, "error", null, "Image generation failed: " + e.getMessage()));
        }
    }

    @Override public String description(Input input, DescriptionOptions opts) { return "Generate image: " + input.name; }
    @Override public Permission.PermissionResult checkPermissions(Input input, ToolUseContext ctx) {
        return new Permission.PermissionResult.Ask("Generate image '" + input.name + "'?", null, null);
    }
    private static String req(ObjectNode n, String f) { if (!n.has(f)) throw new IllegalArgumentException("Missing: " + f); return n.get(f).asText(); }

    public record Input(String name, String prompt, String size) {}
    public record Output(String name, String size, String filePath, String status, String message, String error) {}
}
