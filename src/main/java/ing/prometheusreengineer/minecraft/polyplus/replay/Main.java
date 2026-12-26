package ing.prometheusreengineer.minecraft.polyplus.replay;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code java -jar polyplus-replay.jar <command> [--name value]...}. The game finds it with
 * {@code -Dpolyplus.apiUrl=http://127.0.0.1:<port>}.
 *
 * <ul>
 *   <li>{@code record}: passes everything on to PolyPlus's real server and records it. {@code --out}
 *       (recording.jsonl), {@code --port} (47900), {@code --upstream} (https://plus.polyfrost.org).
 *   <li>{@code sanitize}: cuts a recording down to what can be published ({@link Sanitizer}) and refuses one that can't
 *       be replayed. {@code --in} (recording.jsonl), {@code --out} (published.jsonl).
 *   <li>{@code serve}: plays a recording back ({@link ReplayBackend}). {@code --recording} (published.jsonl),
 *       {@code --port} (47900), and the files to list requests in: {@code --unanswered} (no answer recorded) and
 *       {@code --changes} (would change the account).
 * </ul>
 */
public final class Main {
    private static final Logger log = LoggerFactory.getLogger(Main.class);

    private Main() {}

    public static void main(String[] args) throws Exception {
        Map<String, String> options = new HashMap<>();
        for (int i = 1; i < args.length; i += 2) {
            if (!args[i].startsWith("--") || i + 1 == args.length) {
                throw new IllegalArgumentException("expected --name value, got " + args[i]);
            }
            options.put(args[i].substring(2), args[i + 1]);
        }
        int port = Integer.parseInt(options.getOrDefault("port", "47900"));
        switch (args.length == 0 ? "" : args[0]) {
            case "record" -> {
                URI real = URI.create(options.getOrDefault("upstream", "https://plus.polyfrost.org"));
                RecordingWriter recording =
                        new RecordingWriter(Path.of(options.getOrDefault("out", "recording.jsonl")), real.toString());
                Upstream upstream = Upstream.of(real);
                AtomicInteger connections = new AtomicInteger();
                Server server = new Server(port, () -> new RecordHandler(upstream, recording, connections));
                log.info("Recording {} on 127.0.0.1:{}", real, server.port());
                untilStopped(server, recording);
            }
            case "sanitize" -> {
                Recording raw = Recording.read(Path.of(options.getOrDefault("in", "recording.jsonl")));
                Recording published = Sanitizer.sanitize(raw);
                Set<String> missing = Sanitizer.missing(published);
                if (!missing.isEmpty()) {
                    log.error("The recording can't be replayed; it has no {}", String.join(", no ", missing));
                    System.exit(1);
                }
                published.write(Path.of(options.getOrDefault("out", "published.jsonl")));
                log.info("Kept {} of {} lines", published.lines().size(), raw.lines().size());
            }
            case "serve" -> {
                Recording recording = Recording.read(Path.of(options.getOrDefault("recording", "published.jsonl")));
                ReplayBackend backend =
                        new ReplayBackend(recording, list(options.get("unanswered")), list(options.get("changes")));
                Server server = new Server(port, () -> new ServeHandler(backend));
                log.info("Replaying on 127.0.0.1:{}", server.port());
                untilStopped(server);
            }
            default -> {
                System.err.println("usage: polyplus-replay record|sanitize|serve [--name value]...");
                System.exit(2);
            }
        }
    }

    /** Appends each line to {@code file}, starting it empty; nothing without a file. */
    static Consumer<String> list(String file) throws IOException {
        if (file == null) {
            return line -> {};
        }
        Path path = Path.of(file);
        Files.writeString(path, "");
        return line -> {
            try {
                Files.writeString(path, line + "\n", StandardOpenOption.APPEND);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    private static void untilStopped(AutoCloseable... open) throws InterruptedException {
        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            for (AutoCloseable each : open) {
                try {
                    each.close();
                } catch (Exception e) {
                    log.warn("closing failed", e);
                }
            }
            stopped.countDown();
        }));
        stopped.await();
    }
}
