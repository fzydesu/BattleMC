package mcmap.terrain;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import net.minecraftforge.fml.loading.FMLPaths;

/** The server thread only copies gameplay values. Networking never touches the world. */
final class ArenaBroadcast implements AutoCloseable {
    static final Gson JSON = new Gson();
    record Player(UUID id, String name, String team, int kills, String state) {}
    record Round(String id, String phase, int ticks, String winner, List<Player> players, List<Player> roster) {}
    record Settings(String key, int port, String relay, String uploadKey) {}
    private record Frame(long time, long sequence, Round round) {}

    private final AtomicReference<Frame> pending = new AtomicReference<>();
    private final SecureRandom random = new SecureRandom();
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        var thread = new Thread(task, "BattleMC broadcast");
        thread.setDaemon(true);
        return thread;
    });
    private final SecretKeySpec key;
    private final Settings settings;
    private HttpServer server;
    private volatile byte[] latest;
    private long sequence;
    private long nextWarning;

    static ArenaBroadcast open() {
        var path = FMLPaths.CONFIGDIR.get().resolve("battlemc-broadcast.json");
        if (!Files.isRegularFile(path)) return null;
        try {
            return new ArenaBroadcast(JSON.fromJson(Files.readString(path), Settings.class));
        } catch (Exception e) {
            TerrainMod.LOGGER.warn("Broadcast unavailable, check battlemc-broadcast.json and port", e);
            return null;
        }
    }

    ArenaBroadcast(Settings settings) throws IOException {
        this.settings = settings;
        byte[] secret = HexFormat.of().parseHex(settings.key());
        if (secret.length != 32) throw new IllegalArgumentException("Expected 256-bit broadcast key");
        key = new SecretKeySpec(secret, "AES");
        if (settings.relay() == null || settings.relay().isBlank()) {
            if (settings.port() < 1) throw new IllegalArgumentException("Missing broadcast port");
            server = HttpServer.create(new InetSocketAddress(settings.port()), 8);
            server.createContext("/match", exchange -> {
                try (exchange) {
                    byte[] bytes = latest;
                    if (!exchange.getRequestMethod().equals("GET") || !exchange.getRequestURI().getPath().equals("/match")) {
                        exchange.sendResponseHeaders(404, -1);
                    } else if (bytes == null) {
                        exchange.sendResponseHeaders(204, -1);
                    } else {
                        exchange.getResponseHeaders().add("Cache-Control", "no-store");
                        exchange.sendResponseHeaders(200, bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                }
            });
            server.start();
        }
        worker.scheduleWithFixedDelay(this::sendLatest, 0, 100, TimeUnit.MILLISECONDS);
    }

    void offer(Round round) {
        pending.set(new Frame(System.currentTimeMillis(), ++sequence, round));
    }

    private void sendLatest() {
        Frame frame = pending.getAndSet(null);
        if (frame == null) return;
        try {
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            byte[] plain = JSON.toJson(frame).getBytes(StandardCharsets.UTF_8);
            byte[] encrypted = cipher.doFinal(plain);
            latest = ByteBuffer.allocate(12 + encrypted.length).put(nonce).put(encrypted).array();
            if (server == null) upload(latest);
        } catch (Exception error) {
            if (System.currentTimeMillis() >= nextWarning) {
                nextWarning = System.currentTimeMillis() + 30000;
                TerrainMod.LOGGER.warn("Broadcast update failed, retrying with next frame", error);
            }
        }
    }

    private void upload(byte[] bytes) throws Exception {
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(HexFormat.of().parseHex(settings.uploadKey()), "HmacSHA256"));
        var conn = (HttpURLConnection) URI.create(settings.relay()).toURL().openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(1500);
            conn.setReadTimeout(1500);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("X-Signature", HexFormat.of().formatHex(mac.doFinal(bytes)));
            conn.setFixedLengthStreamingMode(bytes.length);
            try (var out = conn.getOutputStream()) {
                out.write(bytes);
            }
            if (conn.getResponseCode() != 204) throw new IOException("Relay returned " + conn.getResponseCode());
        } finally {
            conn.disconnect();
        }
    }

    @Override public void close() {
        if (server != null) server.stop(0);
        worker.shutdownNow();
    }
}
