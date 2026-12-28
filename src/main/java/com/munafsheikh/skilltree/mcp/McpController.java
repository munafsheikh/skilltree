package com.munafsheikh.skilltree.mcp;

import com.munafsheikh.skilltree.security.SkilltreeUser;
import com.munafsheikh.skilltree.service.BadRequestException;
import com.munafsheikh.skilltree.service.NotFoundException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * MCP over Streamable HTTP, stateless, answering every request with a single JSON response (no SSE stream). Clients
 * authenticate with a personal API token: {@code Authorization: Bearer st_...}.
 */
@RestController
public class McpController {

    static final List<String> SUPPORTED_VERSIONS = List.of("2025-06-18", "2025-03-26", "2024-11-05");

    private final McpTools tools;

    private final String version;

    public McpController(McpTools tools, ObjectProvider<BuildProperties> build) {
        this.tools = tools;
        BuildProperties info = build.getIfAvailable();
        this.version = info == null ? "dev" : info.getVersion();
    }

    @GetMapping("/mcp")
    ResponseEntity<Void> noStream() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header("Allow", "POST").build();
    }

    @PostMapping(path = "/mcp", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Object> handle(@AuthenticationPrincipal SkilltreeUser user, @RequestBody JsonNode message) {
        if (message == null || !message.isObject() || !"2.0".equals(message.path("jsonrpc").asString(""))) {
            return ResponseEntity.badRequest().body(error(null, -32600, "Invalid JSON-RPC 2.0 message"));
        }
        JsonNode id = message.get("id");
        String method = message.path("method").asString("");
        if (id == null || id.isNull()) {
            // Notifications (e.g. notifications/initialized) and client responses need no reply.
            return ResponseEntity.accepted().build();
        }
        JsonNode params = message.path("params");
        try {
            Object result = switch (method) {
                case "initialize" -> initialize(params);
                case "ping" -> Map.of();
                case "tools/list" -> Map.of("tools", McpTools.definitions(user));
                case "tools/call" -> tools.call(user, params.path("name").asString(""), params.path("arguments"));
                case "resources/list" -> Map.of("resources", tools.resources(user));
                case "resources/read" -> Map.of("contents", List.of(tools.read(user, params.path("uri").asString(""))));
                default -> null;
            };
            if (result == null) {
                return ResponseEntity.ok(error(id, -32601, "Method not found: " + method));
            }
            return ResponseEntity.ok(Map.of("jsonrpc", "2.0", "id", id, "result", result));
        } catch (NotFoundException | BadRequestException e) {
            return ResponseEntity.ok(error(id, -32602, e.getMessage()));
        }
    }

    private Map<String, Object> initialize(JsonNode params) {
        String requested = params.path("protocolVersion").asString("");
        String version = SUPPORTED_VERSIONS.contains(requested) ? requested : SUPPORTED_VERSIONS.getFirst();
        return Map.of(
                "protocolVersion", version,
                "capabilities", Map.of("tools", Map.of("listChanged", false),
                        "resources", Map.of("listChanged", false, "subscribe", false)),
                "serverInfo", Map.of("name", "skilltree", "version", version),
                "instructions", "Skill trees: call list_trees, then list_skills or search_skills, then get_skill "
                        + "to read a skill's full instructions. Secrets referenced as ${{ secrets.NAME }} are "
                        + "filled in by get_skill.");
    }

    private static Map<String, Object> error(JsonNode id, int code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", id);
        body.put("error", Map.of("code", code, "message", message));
        return body;
    }
}
