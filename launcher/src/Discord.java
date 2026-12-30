import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/** Habla con Discord por el pipe discord-ipc-N, sin ninguna libreria nativa. */
final class Discord {
    static final String CLIENT_ID = "1587440345875218494";
    private static final long REFRESH_MS = 20_000;
    private static final int OP_HANDSHAKE = 0;
    private static final int OP_FRAME = 1;
    private static final int OP_CLOSE = 2;

    private RandomAccessFile pipe;
    private String signature = "";
    private long sentAt = -1;
    private long nonce;
    private String lastError = "";

    boolean pipeOpen() {
        return pipe != null;
    }

    boolean shown() {
        return !signature.isEmpty();
    }

    void update(String activityJson, String newSignature) {
        boolean fresh = sentAt >= 0 && System.currentTimeMillis() - sentAt < REFRESH_MS;
        if (newSignature.equals(signature) && fresh) {
            return;
        }
        try {
            publish(activityJson);
            if (signature.isEmpty()) {
                AppLog.write("Presence shown");
            }
            signature = newSignature;
            sentAt = System.currentTimeMillis();
            lastError = "";
        } catch (IOException error) {
            fail(error);
        }
    }

    void clear(String reason) {
        if (signature.isEmpty()) {
            return;
        }
        try {
            publish(null);
            AppLog.write("Presence cleared: " + reason);
        } catch (IOException error) {
            fail(error);
        }
        signature = "";
        sentAt = -1;
    }

    private void fail(IOException error) {
        String message = String.valueOf(error.getMessage());
        if (!message.equals(lastError)) {
            AppLog.write("Discord error: " + message);
            lastError = message;
        }
        closeQuietly();
        pipe = null;
        signature = "";
        sentAt = -1;
    }

    private void publish(String activityJson) throws IOException {
        if (pipe == null) {
            pipe = connect();
        }
        nonce++;
        String request = "{\"cmd\":\"SET_ACTIVITY\",\"args\":{\"pid\":" + ProcessHandle.current().pid()
            + ",\"activity\":" + (activityJson == null ? "null" : activityJson) + "},\"nonce\":\"" + nonce + "\"}";
        send(pipe, OP_FRAME, request);
    }

    private static RandomAccessFile connect() throws IOException {
        IOException last = null;
        for (int i = 0; i < 10; i++) {
            try {
                RandomAccessFile candidate = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + i, "rw");
                send(candidate, OP_HANDSHAKE, "{\"v\":1,\"client_id\":\"" + CLIENT_ID + "\"}");
                AppLog.write("Discord connected");
                return candidate;
            } catch (IOException error) {
                last = error;
            }
        }
        throw last != null ? last : new IOException("Discord is not running");
    }

    private static void send(RandomAccessFile pipe, int opcode, String body) throws IOException {
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        byte[] packet = new byte[8 + data.length];
        writeLE(packet, 0, opcode);
        writeLE(packet, 4, data.length);
        System.arraycopy(data, 0, packet, 8, data.length);
        pipe.write(packet);

        byte[] header = new byte[8];
        pipe.readFully(header);
        int length = readLE(header, 4);
        byte[] reply = new byte[Math.max(0, Math.min(length, 1 << 20))];
        pipe.readFully(reply);
        String text = new String(reply, StandardCharsets.UTF_8);
        if ((header[0] & 0xFF) == OP_CLOSE || text.contains("\"evt\":\"ERROR\"")) {
            throw new IOException(text);
        }
    }

    private static void writeLE(byte[] buffer, int offset, int value) {
        buffer[offset] = (byte) value;
        buffer[offset + 1] = (byte) (value >> 8);
        buffer[offset + 2] = (byte) (value >> 16);
        buffer[offset + 3] = (byte) (value >> 24);
    }

    private static int readLE(byte[] buffer, int offset) {
        return (buffer[offset] & 0xFF) | ((buffer[offset + 1] & 0xFF) << 8)
            | ((buffer[offset + 2] & 0xFF) << 16) | ((buffer[offset + 3] & 0xFF) << 24);
    }

    private void closeQuietly() {
        if (pipe != null) {
            try {
                pipe.close();
            } catch (IOException ignored) {
            }
        }
    }
}
