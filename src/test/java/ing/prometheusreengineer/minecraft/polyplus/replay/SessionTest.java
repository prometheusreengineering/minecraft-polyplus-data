package ing.prometheusreengineer.minecraft.polyplus.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A made-up session, with everything a real one can leak, all the way through: recorded from a server, cut down for
 * publishing, and played back.
 */
class SessionTest {
    private static final String ME = "1b2c3d4e-0000-4000-8000-000000000001";
    private static final String FRIEND = "1b2c3d4e-0000-4000-8000-000000000002";

    /** What the made-up account's server answers. */
    private static final List<String> SESSION = List.of(
            get("/cosmetics", "{'cosmetics':[{'id':22,'type':'cape','name':'Pride Cape','variants':[{'id':23}]}]}"),
            get("/cosmetics/player", "{'cosmetics':[],'emotes':[],'equipped':{'cape':23},'particle_color':7}"),
            get("/account/status", "{'status':'online'}"),
            get("/account/links", "[{'provider':'discord','provider_user_id':'99887766','username':'SecretName'}]"),
            get("/v1/social/friends", "{'items':[{'player':'" + FRIEND + "'}],'cursor':'SecretName'}"),
            get("/v1/party", "{'id':'SecretName','size':3,'open':true,'leader':'" + ME + "'}"),
            get("/v1/secret", "{'name':'SecretName'}"),
            "{'type':'http','method':'PUT','path':'/account/mods','status':204}",
            ws("client", "{'type':'GetActiveCosmetics','players':['" + ME + "']}"),
            ws("server", "{'type':'CosmeticsInfo','cosmetics':{'" + ME.replace("-", "") + "':[23],'" + FRIEND + "':[23]}}"),
            ws("client", "{'type':'SubscribePlayers','players':['" + ME + "','" + FRIEND + "'],'request_id':1}"),
            ws("server", "{'type':'SubscriptionSnapshot','request_id':1,'users':['" + ME + "','" + FRIEND + "'],"
                    + "'equipped':{'" + ME + "':{'cape':23},'" + FRIEND + "':{'cape':23}}}"));

    @TempDir
    Path folder;

    private static String get(String path, String body) {
        return "{'type':'http','method':'GET','path':'" + path + "','status':200,'contentType':'application/json','body':"
                + body + "}";
    }

    private static String ws(String from, String message) {
        return "{'type':'ws','conn':1,'from':'" + from + "','message':" + message + "}";
    }

    private static JsonObject json(String text) {
        return Recording.parse(text.replace('\'', '"')).getAsJsonObject();
    }

    private static Recording session(List<String> lines) {
        return new Recording(json("{'type':'recording','version':1}"), lines.stream().map(SessionTest::json).toList());
    }

    private static final class Client implements AutoCloseable, WebSocket.Listener {
        private final HttpClient http = HttpClient.newHttpClient();
        private final String base;
        private final BlockingQueue<JsonObject> received = new LinkedBlockingQueue<>();
        private WebSocket socket;

        Client(Server server) {
            base = "127.0.0.1:" + server.port();
        }

        HttpResponse<String> send(String method, String path) throws Exception {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + base + path))
                    .header("Authorization", "Bearer secret-token")
                    .method(method, HttpRequest.BodyPublishers.ofString("{}")).build();
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        }

        void open() {
            socket = http.newWebSocketBuilder().buildAsync(URI.create("ws://" + base + "/websocket"), this).join();
        }

        JsonObject ask(String message) throws Exception {
            tell(message);
            return received.poll(10, TimeUnit.SECONDS);
        }

        void tell(String message) {
            socket.sendText(message.replace('\'', '"'), true).join();
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            received.add(Recording.parse(data.toString()).getAsJsonObject());
            ws.request(1);
            return null;
        }

        @Override
        public void close() {
            if (socket != null) {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "").join();
            }
            http.close();
        }
    }

    @Test
    void aSessionIsRecordedCutDownAndPlayedBack() throws Exception {
        Path raw = folder.resolve("recording.jsonl");
        Path published = folder.resolve("published.jsonl");
        ReplayBackend account = new ReplayBackend(session(SESSION), what -> {}, what -> {});
        try (RecordingWriter recording = new RecordingWriter(raw, "test");
                Server real = new Server(0, () -> new ServeHandler(account))) {
            Upstream upstream = Upstream.of(URI.create("http://127.0.0.1:" + real.port()));
            AtomicInteger connections = new AtomicInteger();
            try (Server recorder = new Server(0, () -> new RecordHandler(upstream, recording, connections));
                    Client game = new Client(recorder)) {
                assertEquals(200, game.send("POST", "/account/login?username=SecretName&server_id=abc").statusCode());
                for (String path : List.of("/cosmetics", "/cosmetics/player", "/account/links", "/account/status",
                        "/v1/social/friends?limit=50", "/v1/party", "/v1/secret")) {
                    assertEquals(200, game.send("GET", path).statusCode(), path);
                }
                assertEquals(204, game.send("PUT", "/account/mods").statusCode());
                game.open();
                assertEquals("CosmeticsInfo",
                        game.ask("{'type':'GetActiveCosmetics','players':['" + ME + "']}").get("type").getAsString());
                assertEquals(8, game.ask("{'type':'SubscribePlayers','players':['" + ME + "'],'request_id':8}")
                        .get("request_id").getAsInt());
            }
        }
        String recorded = Files.readString(raw);
        assertFalse(recorded.contains("secret-token"), "a header was recorded");
        assertFalse(recorded.contains("abc"), "the sign-in was recorded");

        Main.main(new String[]{"sanitize", "--in", raw.toString(), "--out", published.toString()});
        String text = Files.readString(published);
        for (String personal : List.of("SecretName", "99887766", ME, ME.replace("-", ""), FRIEND, "/v1/secret")) {
            assertFalse(text.contains(personal), personal + " was published");
        }

        List<String> unanswered = new ArrayList<>();
        List<String> changes = new ArrayList<>();
        ReplayBackend replayed = new ReplayBackend(Recording.read(published), unanswered::add, changes::add);
        try (Server replay = new Server(0, () -> new ServeHandler(replayed)); Client game = new Client(replay)) {
            assertEquals(ReplayBackend.TOKEN,
                    json(game.send("POST", "/account/refresh").body()).get("token").getAsString());
            assertEquals(json("{'cosmetics':[{'id':22,'type':'cape','name':'Pride Cape','variants':[{'id':23}]}]}"),
                    json(game.send("GET", "/cosmetics").body()));
            assertEquals(json("{'cosmetics':[],'emotes':[],'equipped':{'cape':23},'particle_color':7}"),
                    json(game.send("GET", "/cosmetics/player").body()));
            assertEquals("[]", game.send("GET", "/account/links").body());
            assertEquals(json("{'status':'online'}"), json(game.send("GET", "/account/status").body()));
            assertEquals(json("{'items':[],'cursor':null}"),
                    json(game.send("GET", "/v1/social/friends?limit=50").body()));
            assertEquals(json("{'id':'','size':0,'open':true,'leader':''}"), json(game.send("GET", "/v1/party").body()));
            assertEquals(204, game.send("PUT", "/account/mods").statusCode());
            assertEquals(404, game.send("GET", "/v1/secret").statusCode());
            assertEquals(404, game.send("GET", "/v1/secret").statusCode());
            assertEquals(403, game.send("POST", "/oidc/authorize").statusCode());
            assertEquals(403, game.send("PUT", "/cosmetics/player").statusCode());

            game.open();
            String me = Sanitizer.USER_ID;
            assertEquals(json("{'type':'CosmeticsInfo','cosmetics':{'" + me + "':[23]}}"),
                    game.ask("{'type':'GetActiveCosmetics','players':['" + me + "']}"));
            game.tell("{'type':'PlayEmote','emote_id':5}");
            game.tell("{'type':'SendPing'}");
            assertEquals(json("{'type':'SubscriptionSnapshot','request_id':42,'users':['" + me + "'],'equipped':{'" + me
                    + "':{'cape':23}}}"), game.ask("{'type':'SubscribePlayers','players':['" + me + "'],'request_id':42}"));
        }
        assertEquals(List.of("GET /v1/secret", "ws SendPing"), unanswered);
        assertEquals(List.of("PUT /cosmetics/player", "ws PlayEmote"), changes);
    }

    @Test
    void aRecordingThatDoesNotSayWhoseItIsIsRefused() {
        Recording signedOut = session(SESSION.subList(0, 7));
        assertThrows(IllegalArgumentException.class, () -> Sanitizer.sanitize(signedOut));
    }

    @Test
    void aRecordingWithAPersonalValueLeftIsRefused() {
        List<String> lines = new ArrayList<>(SESSION);
        lines.add(get("/cosmetics/definitions", "{'token':'eyJhbGciOi.x'}"));
        assertThrows(IllegalStateException.class, () -> Sanitizer.sanitize(session(lines)));
    }

    @Test
    void aRecordingSaysWhatItLacksForAReplay() {
        Recording published = Sanitizer.sanitize(session(List.of(SESSION.get(0), SESSION.get(8))));
        assertEquals(Set.of("GET /cosmetics/player", "ws CosmeticsInfo"), Sanitizer.missing(published));
        assertTrue(Sanitizer.missing(Sanitizer.sanitize(session(SESSION))).isEmpty());
    }

    @Test
    void jsonBodiesAreToldFromText() {
        assertNull(Bodies.json("Authorization header was missing"));
        assertNull(Bodies.json("{broken"));
    }
}
