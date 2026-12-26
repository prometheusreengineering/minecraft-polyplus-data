package ing.prometheusreengineer.minecraft.polyplus.replay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Cuts a raw recording down to what a replay needs and nothing that says whose session it was, before it's published.
 * It works from allowlists, so whatever PolyPlus adds later is dropped until it's added here:
 *
 * <ul>
 *   <li>{@link #COSMETICS}: the catalog, the same for everyone, and what the account owns and wears, which is made of
 *       catalog entries. Kept as recorded.
 *   <li>{@link #PERSONAL}: what else PolyPlus asks for as it starts. Kept in shape only: lists (friends, invites,
 *       groups, linked accounts) are emptied and strings blanked, but for a status word.
 *   <li>Of the websocket, {@link #MESSAGES}, with other players' entries taken out.
 * </ul>
 *
 * <p>The account's id becomes {@link #USER_ID}, the one Verity's offline player has, so a replayed game finds itself in
 * it. The result is then checked: if the account's id or a token is still in it, {@link #sanitize} refuses.
 */
final class Sanitizer {
    /** Verity's offline player, "Verity". */
    static final String USER_ID =
            UUID.nameUUIDFromBytes("OfflinePlayer:Verity".getBytes(StandardCharsets.UTF_8)).toString();

    static final Set<String> COSMETICS = Set.of("/cosmetics", "/cosmetics/definitions", "/cosmetics/player");
    static final Set<String> PERSONAL = Set.of(
            "/account/links",
            "/account/shared-emote-privacy",
            "/account/status",
            "/sessions/invites/incoming",
            "/v1/events",
            "/v1/groups",
            "/v1/party",
            "/v1/party/invites/incoming",
            "/v1/party/invites/outgoing",
            "/v1/social/blocked",
            "/v1/social/friends",
            "/v1/social/requests/incoming",
            "/v1/social/requests/outgoing");
    /** Changes PolyPlus makes as it starts; only that they were accepted is kept. */
    static final Set<String> REPORTS = Set.of("/account/mods", "/account/shared-emote-privacy", "/account/status");

    static final Set<String> MESSAGES =
            Set.of("GetActiveCosmetics", "SubscribePlayers", "SetPetPreferences", "CosmeticsInfo", "SubscriptionSnapshot");

    private static final Pattern WORD = Pattern.compile("[a-z_]{1,24}");
    private static final Set<String> WORDS_UNDER = Set.of("status", "privacy");
    private static final Pattern UUIDS = Pattern.compile(
            "[0-9a-f]{8}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{12}", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOKEN = Pattern.compile("eyJ[A-Za-z0-9_-]+\\.|[Bb]earer ");

    private final Pattern userId;

    private Sanitizer(String userId) {
        this.userId = pattern(userId);
    }

    /** The published form of {@code raw}; fails rather than return one that still says whose session it was. */
    static Recording sanitize(Recording raw) {
        String userId = userId(raw);
        Sanitizer sanitizer = new Sanitizer(userId);
        JsonObject header = raw.header().deepCopy();
        header.addProperty("sanitized", true);
        List<JsonObject> lines = new ArrayList<>();
        for (JsonObject line : raw.lines()) {
            JsonObject kept = switch (Recording.type(line)) {
                case "http" -> sanitizer.http(line);
                case "ws" -> sanitizer.message(line);
                default -> null;
            };
            if (kept != null) {
                lines.add(kept);
            }
        }
        for (JsonObject line : lines) {
            String text = Recording.GSON.toJson(line);
            if (pattern(userId).matcher(text).find() || TOKEN.matcher(text).find()) {
                throw new IllegalStateException("the account's id or a token is still in "
                        + Recording.type(line) + " " + (line.has("path") ? line.get("path") : line.get("from"))
                        + ": extend Sanitizer");
            }
        }
        return new Recording(header, List.copyOf(lines));
    }

    /** Whose session it is: PolyPlus's websocket first asks for the player's own cosmetics. */
    private static String userId(Recording raw) {
        for (JsonObject line : raw.lines()) {
            if (!"ws".equals(Recording.type(line)) || !"client".equals(string(line, "from")) || !line.has("message")) {
                continue;
            }
            JsonObject message = line.getAsJsonObject("message");
            if ("GetActiveCosmetics".equals(string(message, "type"))) {
                JsonArray players = message.getAsJsonArray("players");
                if (players.size() == 1) {
                    return UUID.fromString(players.get(0).getAsString()).toString();
                }
            }
        }
        throw new IllegalArgumentException("the recording never asks for the player's own cosmetics on the websocket,"
                + " so it can't tell whose session it is: did the game sign in?");
    }

    private static Pattern pattern(String uuid) {
        return Pattern.compile(uuid.replace("-", "-?"), Pattern.CASE_INSENSITIVE);
    }

    private JsonObject http(JsonObject line) {
        String method = string(line, "method");
        String path = Recording.bare(string(line, "path"));
        if (!line.has("status")) {
            return null;
        }
        JsonObject out = new JsonObject();
        for (String field : List.of("type", "t", "method", "status", "contentType")) {
            if (line.has(field)) {
                out.add(field, line.get(field));
            }
        }
        if ("GET".equals(method) && COSMETICS.contains(path)) {
            out.addProperty("path", userId.matcher(string(line, "path")).replaceAll(USER_ID));
            if (line.has("body")) {
                out.add("body", replaceUser(line.get("body")));
            }
            return out;
        }
        if ("GET".equals(method) && PERSONAL.contains(path)) {
            out.addProperty("path", path);
            if (line.has("body")) {
                out.add("body", shape(null, line.get("body")));
            }
            return out;
        }
        if ("PUT".equals(method) && REPORTS.contains(path)) {
            out.addProperty("path", path);
            return out;
        }
        return null;
    }

    private JsonObject message(JsonObject line) {
        if (!line.has("message") || !line.get("message").isJsonObject()) {
            return null;
        }
        JsonObject message = line.getAsJsonObject("message");
        if (!MESSAGES.contains(string(message, "type"))) {
            return null;
        }
        JsonObject out = new JsonObject();
        for (String field : List.of("type", "t", "conn", "from")) {
            out.add(field, line.get(field));
        }
        out.add("message", withoutOthers(replaceUser(message)));
        return out;
    }

    private JsonElement replaceUser(JsonElement element) {
        return Recording.parse(userId.matcher(Recording.GSON.toJson(element)).replaceAll(USER_ID));
    }

    /** A copy without the entries keyed by, or naming, any other player. */
    private static JsonElement withoutOthers(JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject out = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (!isOther(entry.getKey())) {
                    out.add(entry.getKey(), withoutOthers(entry.getValue()));
                }
            }
            return out;
        }
        if (element.isJsonArray()) {
            JsonArray out = new JsonArray();
            for (JsonElement item : element.getAsJsonArray()) {
                if (!(isString(item) && isOther(item.getAsString()))) {
                    out.add(withoutOthers(item));
                }
            }
            return out;
        }
        return isString(element) && isOther(element.getAsString()) ? JsonNull.INSTANCE : element;
    }

    private static boolean isOther(String text) {
        return UUIDS.matcher(text).matches() && !text.equalsIgnoreCase(USER_ID);
    }

    /** {@code element}'s shape: lists emptied, strings blanked, numbers zeroed. */
    private static JsonElement shape(String key, JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject out = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                out.add(entry.getKey(), shape(entry.getKey(), entry.getValue()));
            }
            return out;
        }
        if (element.isJsonArray()) {
            return new JsonArray();
        }
        if (element.isJsonNull() || "cursor".equals(key)) {
            return JsonNull.INSTANCE;
        }
        JsonPrimitive value = element.getAsJsonPrimitive();
        if (value.isNumber()) {
            return new JsonPrimitive(0);
        }
        boolean word = value.isString() && WORDS_UNDER.contains(String.valueOf(key)) && WORD.matcher(value.getAsString()).matches();
        return value.isBoolean() || word ? value : new JsonPrimitive("");
    }

    /** What a replay can't do without that {@code published} lacks; empty when it can be replayed. */
    static Set<String> missing(Recording published) {
        Set<String> missing = new LinkedHashSet<>(List.of("GET /cosmetics", "GET /cosmetics/player", "ws CosmeticsInfo"));
        for (JsonObject line : published.lines()) {
            if ("ws".equals(Recording.type(line))) {
                missing.remove("ws " + string(line.getAsJsonObject("message"), "type"));
            } else if (line.get("status").getAsInt() == 200 && line.has("body")) {
                missing.remove(string(line, "method") + " " + Recording.bare(string(line, "path")));
            }
        }
        return missing;
    }

    private static boolean isString(JsonElement element) {
        return element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
    }

    static String string(JsonObject object, String field) {
        return object.has(field) && object.get(field).isJsonPrimitive() ? object.get(field).getAsString() : "";
    }
}
