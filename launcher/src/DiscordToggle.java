import androidx.compose.material3.IconButtonKt;
import androidx.compose.runtime.Composer;
import androidx.compose.runtime.MutableState;
import androidx.compose.runtime.SnapshotStateKt;
import androidx.compose.ui.Modifier;
import androidx.compose.ui.graphics.ImageBitmap;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function2;

public final class DiscordToggle {
    private static final Path DISABLED_FLAG = AppLog.DATA_DIR.resolve("presence.off");
    private static final long WHITE = 0xFFFFFFFF00000000L;
    private static final MutableState<Boolean> ENABLED = SnapshotStateKt.mutableStateOf(
        !Files.exists(DISABLED_FLAG), SnapshotStateKt.structuralEqualityPolicy());
    private static final ImageBitmap ON = load("/discord_on.png");
    private static final ImageBitmap OFF = load("/discord_off.png");
    private static final MethodHandle ICON;
    private static final MethodHandle SIZE;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            ICON = lookup.findStatic(Class.forName("androidx.compose.material3.IconKt"), "Icon-ww6aTOc",
                MethodType.methodType(void.class, ImageBitmap.class, String.class, Modifier.class, long.class,
                    Composer.class, int.class, int.class));
            SIZE = lookup.findStatic(Class.forName("androidx.compose.foundation.layout.SizeKt"), "size-3ABfNKs",
                MethodType.methodType(Modifier.class, Modifier.class, float.class));
        } catch (ReflectiveOperationException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static ImageBitmap load(String name) {
        try {
            BufferedImage image = ImageIO.read(DiscordToggle.class.getResource(name));
            return (ImageBitmap) Class.forName("androidx.compose.ui.graphics.DesktopImageConverters_desktopKt")
                .getMethod("toComposeImageBitmap", BufferedImage.class)
                .invoke(null, image);
        } catch (IOException | ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static volatile String anime;
    private static volatile int number;

    /** Lo llama el reproductor con el anime y episodio que tiene en pantalla. */
    public static void nowPlaying(String animeName, int episodeNumber) {
        anime = animeName;
        number = episodeNumber;
    }

    static String anime() {
        return anime;
    }

    static int number() {
        return number;
    }

    public static void render(Composer composer, float size) {
        composer.startReplaceGroup(1145656131);
        Function0<Unit> onClick = DiscordToggle::toggle;
        Function2<Composer, Integer, Unit> content = (inner, changed) -> {
            boolean enabled = ENABLED.getValue();
            try {
                Modifier modifier = (Modifier) SIZE.invoke((Modifier) Modifier.Companion, size);
                ICON.invoke(enabled ? ON : OFF,
                    enabled ? "Presencia de Discord activada" : "Presencia de Discord desactivada",
                    modifier, WHITE, inner, 0, 0);
            } catch (Throwable error) {
                throw new IllegalStateException(error);
            }
            return Unit.INSTANCE;
        };
        IconButtonKt.IconButton(onClick, null, false, null, null, null, content, composer, 0, 62);
        composer.endReplaceGroup();
    }

    private static Unit toggle() {
        try {
            boolean enabled = !ENABLED.getValue();
            if (enabled) {
                Files.deleteIfExists(DISABLED_FLAG);
            } else {
                Files.writeString(DISABLED_FLAG, "");
            }
            ENABLED.setValue(enabled);
            AppLog.write("Presence " + (enabled ? "enabled" : "disabled"));
        } catch (IOException error) {
            AppLog.write("Toggle error: " + error);
        }
        return Unit.INSTANCE;
    }
}
