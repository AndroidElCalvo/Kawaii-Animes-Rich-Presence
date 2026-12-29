import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public class Launcher {
    public static void main(String[] args) throws Throwable {
        AppLog.reset();
        try {
            System.load(extractDll().toAbsolutePath().toString());
        } catch (Throwable error) {
            StringWriter trace = new StringWriter();
            error.printStackTrace(new PrintWriter(trace));
            AppLog.write("No se pudo cargar presence.dll: " + trace);
        }
        Class.forName("com.darkdeveloper.kawaiianimes.MainKt")
             .getMethod("main", String[].class)
             .invoke(null, (Object) args);
    }

    private static Path extractDll() throws IOException {
        byte[] dll;
        try (InputStream in = Launcher.class.getResourceAsStream("/presence.dll")) {
            if (in == null) {
                throw new FileNotFoundException("presence.dll no esta en el jar");
            }
            dll = in.readAllBytes();
        }
        Path target = AppLog.DATA_DIR.resolve("native").resolve("presence.dll");
        Files.createDirectories(target.getParent());
        if (!Files.exists(target) || !Arrays.equals(Files.readAllBytes(target), dll)) {
            Files.write(target, dll);
        }
        return target;
    }
}
