import java.io.FileNotFoundException;
import java.io.PrintWriter;
import java.io.StringWriter;

public class Launcher {
    public static void main(String[] args) throws Throwable {
        AppLog.reset();
        // Antes de que la app cargue la clase del reproductor
        try {
            PlayerPatcher.apply();
        } catch (Throwable error) {
            AppLog.write("No se parcheo el reproductor: " + error);
        }
        try {
            PresenceWorker.start();
        } catch (Throwable error) {
            StringWriter trace = new StringWriter();
            error.printStackTrace(new PrintWriter(trace));
            AppLog.write("No se pudo iniciar la presencia: " + trace);
        }
        Class.forName("com.darkdeveloper.kawaiianimes.MainKt")
             .getMethod("main", String[].class)
             .invoke(null, (Object) args);
    }
}
