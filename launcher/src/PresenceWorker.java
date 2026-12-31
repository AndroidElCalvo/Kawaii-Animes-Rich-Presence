import com.darkdeveloper.kawaiianimes.ui.player.platform.PlatformPlayer;
import com.darkdeveloper.kawaiianimes.ui.player.platform.PlaybackState;
import kotlin.jvm.internal.Reflection;
import kotlin.reflect.KClass;
import kotlinx.coroutines.flow.StateFlow;
import org.koin.core.Koin;
import org.koin.core.context.GlobalContext;

import java.nio.file.Files;

/**
 * Reemplaza por completo a presence.dll: lee el estado de reproduccion directo
 * de PlatformPlayer (el singleton de Koin que ya usa la app para mpv), sin
 * ganchos nativos ni DLL. Requiere que PlatformPlayer siga siendo publico y
 * siga exponiendo getState()/snapshotPositionMs() tal como en esta version de
 * la app: si Kawaii Animes cambia esas clases, hay que revisar esto.
 */
final class PresenceWorker implements Runnable {
    private static final long TICK_MS = 1000;
    private static final long PAUSE_LIMIT_MS = 300_000;

    private final Discord discord = new Discord();
    private final Metadata metadata = new Metadata();
    private String logo = "logo";
    private PresenceDatabase database;
    private String lastEpisodeId = "";
    private String lastDbError = "";
    private long lastPlayedAt = -1;
    private double unsaved = 0;
    private long previousTick = System.currentTimeMillis();

    static void start() {
        Thread thread = new Thread(new PresenceWorker(), "presence-worker");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void run() {
        try {
            Files.createDirectories(AppLog.DATA_DIR);
        } catch (Exception ignored) {
        }
        try {
            database = new PresenceDatabase();
        } catch (Exception error) {
            AppLog.write("History error: " + error);
        }
        logo = Metadata.appLogo();

        PlatformPlayer player = null;
        while (player == null) {
            player = tryGetPlayer();
            if (player == null) {
                sleep(TICK_MS);
            }
        }
        AppLog.write("Presence conectada a PlatformPlayer");

        while (true) {
            try {
                tick(player);
            } catch (Throwable error) {
                AppLog.write("Presence worker error: " + error);
            }
            sleep(TICK_MS);
        }
    }

    private static PlatformPlayer tryGetPlayer() {
        try {
            Koin koin = GlobalContext.INSTANCE.get();
            KClass kClass = Reflection.getOrCreateKotlinClass(PlatformPlayer.class);
            return (PlatformPlayer) koin.get(kClass, null, null);
        } catch (Throwable error) {
            return null;
        }
    }

    private void tick(PlatformPlayer player) throws Exception {
        long nowMs = System.currentTimeMillis();
        double step = Math.min((nowMs - previousTick) / 1000.0, 5.0);
        previousTick = nowMs;

        StateFlow stateFlow = player.getState();
        PlaybackState state = (PlaybackState) stateFlow.getValue();
        boolean hasMedia = state.getDurationMs() > 0 || state.isPlaying() || state.isBuffering();
        // Al salir del reproductor, el panel de video se quita de la ventana
        if (!hasMedia || !player.getVideoPanel().isDisplayable()) {
            discord.clear("sin reproduccion activa");
            lastPlayedAt = -1;
            return;
        }

        PresenceDatabase.Episode episode;
        try {
            episode = PresenceDatabase.currentEpisode();
        } catch (Exception error) {
            String message = String.valueOf(error.getMessage());
            if (!message.equals(lastDbError)) {
                AppLog.write("Database error: " + message);
                lastDbError = message;
            }
            return;
        }
        lastDbError = "";
        // La base de datos se actualiza tarde al cambiar de capitulo: manda el reproductor
        String anime = DiscordToggle.anime();
        if (anime != null && !anime.isEmpty()) {
            episode = PresenceDatabase.playing(episode, anime, DiscordToggle.number());
        }
        if (episode == null) {
            return;
        }

        if (!episode.id.equals(lastEpisodeId)) {
            AppLog.write("Watching " + episode.anime + " episode " + episode.number);
            lastEpisodeId = episode.id;
        }

        if (state.isPlaying()) {
            lastPlayedAt = nowMs;
            if (database != null) {
                try {
                    database.add(episode, step);
                } catch (Exception error) {
                    AppLog.write("History error: " + error);
                }
            }
            unsaved += step;
        }
        if (unsaved >= 60.0 || (!state.isPlaying() && unsaved > 0.0)) {
            if (database != null) {
                database.exportSummary();
            }
            unsaved = 0;
        }

        if (!enabled()) {
            discord.clear("disabled by user");
            return;
        }
        if (lastPlayedAt < 0 || nowMs - lastPlayedAt > PAUSE_LIMIT_MS) {
            discord.clear("paused too long");
            return;
        }

        // Mientras carga no hay duracion: se deja la actividad anterior
        if (state.getDurationMs() <= 0) {
            return;
        }

        Metadata.Info info = metadata.info(episode.anime);
        String title = clamp(info.title);
        String poster = (episode.poster == null || episode.poster.isEmpty())
            ? "logo" : Metadata.posterUrl(episode.poster);

        long nowSec = nowMs / 1000;
        long startSec = nowSec - Math.max(state.getPositionMs(), 0) / 1000;
        StringBuilder timestamps = new StringBuilder("{\"start\":").append(startSec * 1000);
        if (state.getDurationMs() > 0) {
            timestamps.append(",\"end\":").append(startSec * 1000 + state.getDurationMs());
        }
        timestamps.append('}');

        String activity = "{"
            + "\"type\":3,"
            + "\"details\":" + jsonString(title) + ","
            + "\"state\":" + jsonString(info.label + " | Episodio " + episode.number) + ","
            + "\"timestamps\":" + timestamps + ","
            + "\"assets\":{"
            + "\"large_image\":" + jsonString(poster) + ","
            + "\"large_text\":" + jsonString(title) + ","
            + "\"small_image\":" + jsonString(logo) + ","
            + "\"small_text\":\"Kawaii Animes\""
            + "},"
            + "\"instance\":false"
            + "}";
        long marker = state.isPlaying() ? startSec / 5 : nowSec / 4;
        String signature = episode.id + " " + state.isPlaying() + " " + marker;
        discord.update(activity, signature);
    }

    private static boolean enabled() {
        return !Files.exists(AppLog.DATA_DIR.resolve("presence.off"));
    }

    private static String clamp(String text) {
        String shortened = text.length() > 128 ? text.substring(0, 128) : text;
        if (shortened.length() < 2) {
            shortened = shortened + " ";
        }
        return shortened;
    }

    private static String jsonString(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.append('"').toString();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
