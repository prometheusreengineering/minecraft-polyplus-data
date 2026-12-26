package ing.prometheusreengineer.minecraft.polyplus.replay;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * PolyPlus's server as it was recorded. Every request gets the first answer recorded for it, and every websocket
 * message the recorded answer to one of its type. Only what's never recorded is made up: the sign-in, whose token means
 * nothing. What the recording has no answer for is a 404, noted as unanswered; what would change the account is
 * refused, noted as a change: the patch answers those itself.
 */
final class ReplayBackend {
    static final String TOKEN = "prometheus-replay";

    private static final Map<String, String> ANSWERS =
            Map.of("GetActiveCosmetics", "CosmeticsInfo", "SubscribePlayers", "SubscriptionSnapshot");
    private static final Set<String> CHANGES = Set.of("PUT /cosmetics/player", "ws PlayEmote", "ws StopEmote",
            "ws SetEquippedCosmetic", "ws SetParticleColor", "ws SetCosmeticColors");

    record Reply(int status, String contentType, byte[] body) {
        static final Reply NONE = new Reply(404, null, new byte[0]);

        static Reply json(int status, Object json) {
            return new Reply(status, "application/json", Recording.GSON.toJson(json).getBytes(StandardCharsets.UTF_8));
        }
    }

    private final Map<String, Reply> replies = new HashMap<>();
    private final Map<String, JsonObject> messages = new HashMap<>();
    private final Consumer<String> unanswered;
    private final Consumer<String> changes;
    private final Set<String> noted = new HashSet<>();

    /** {@code unanswered} gets each request there's no answer for once, {@code changes} every one. */
    ReplayBackend(Recording recording, Consumer<String> unanswered, Consumer<String> changes) {
        this.unanswered = unanswered;
        this.changes = changes;
        for (JsonObject line : recording.lines()) {
            if ("ws".equals(Recording.type(line))) {
                JsonObject message = line.getAsJsonObject("message");
                messages.putIfAbsent(Sanitizer.string(message, "type"), message);
                continue;
            }
            int status = line.get("status").getAsInt();
            String path = Sanitizer.string(line, "path");
            Reply reply = line.has("body")
                    ? Reply.json(status, line.get("body"))
                    : new Reply(status, null, new byte[0]);
            replies.putIfAbsent(line.get("method").getAsString() + " " + path, reply);
            replies.putIfAbsent(line.get("method").getAsString() + " " + Recording.bare(path), reply);
        }
    }

    Reply http(String method, String path) {
        String bare = Recording.bare(path);
        if ("POST".equals(method) && (bare.equals("/account/login") || bare.equals("/account/refresh"))) {
            return Reply.json(200, Map.of("token", TOKEN));
        }
        if (Redaction.isLogin(path)) {
            return new Reply(403, null, new byte[0]); // Epic's services, which nothing here needs
        }
        String request = method + " " + bare;
        if (CHANGES.contains(request)) {
            changes.accept(request);
            return new Reply(403, null, new byte[0]);
        }
        Reply reply = replies.getOrDefault(method + " " + path, replies.get(request));
        if (reply == null) {
            noteUnanswered(request);
            return Reply.NONE;
        }
        return reply;
    }

    /** The answers to a websocket message, with its request id. */
    List<JsonObject> message(JsonObject message) {
        String type = Sanitizer.string(message, "type");
        if (CHANGES.contains("ws " + type)) {
            changes.accept("ws " + type);
            return List.of();
        }
        JsonObject answer = messages.get(ANSWERS.getOrDefault(type, ""));
        if (answer == null) {
            if (!messages.containsKey(type) || ANSWERS.containsKey(type)) {
                noteUnanswered("ws " + type);
            }
            return List.of();
        }
        answer = answer.deepCopy();
        if (message.has("request_id")) {
            answer.add("request_id", message.get("request_id"));
        }
        return List.of(answer);
    }

    private void noteUnanswered(String what) {
        synchronized (noted) {
            if (noted.add(what)) {
                unanswered.accept(what);
            }
        }
    }
}
