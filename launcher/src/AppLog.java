import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

final class AppLog {
    static final Path DATA_DIR = Path.of(String.valueOf(System.getenv("APPDATA")), "KawaiiAnimes");
    private static final Path FILE = DATA_DIR.resolve("latest.log");
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private AppLog() {
    }

    static void reset() {
        try {
            Files.createDirectories(DATA_DIR);
            Files.deleteIfExists(DATA_DIR.resolve("presencia.log"));
            Files.writeString(FILE, "");
        } catch (IOException error) {
            error.printStackTrace();
        }
    }

    static void write(String message) {
        String line = "[" + LocalDateTime.now().format(FORMAT) + "] [launcher] " + message + "\n";
        try {
            Files.writeString(FILE, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException error) {
            error.printStackTrace();
        }
    }
}
