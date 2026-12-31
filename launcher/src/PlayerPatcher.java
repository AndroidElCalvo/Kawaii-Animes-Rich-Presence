import com.darkdeveloper.kawaiianimes.ui.player.screen.PresenceAnchor;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.net.URL;
import java.util.Collections;
import java.util.List;

/**
 * Agrega los ganchos a la clase de controles de la version INSTALADA de la app,
 * en memoria y al arrancar. No se guarda ninguna copia de clases de la app.
 * Si la app cambia y no se reconocen los puntos de insercion, no se toca nada:
 * el reproductor funciona normal y solo falta el boton.
 */
public final class PlayerPatcher {
    private static final String PACKAGE = "com.darkdeveloper.kawaiianimes.ui.player.";
    private static final String TARGET = PACKAGE + "screen.CommonPlayerControlsKt";
    private static final ClassDesc TOGGLE = ClassDesc.of("DiscordToggle");
    private static final ClassDesc ICON_BUTTONS = ClassDesc.of("androidx.compose.material3.IconButtonKt");
    private static final ClassDesc STATE = ClassDesc.of(PACKAGE + "platform.PlaybackState");
    private static final ClassDesc STRING = ConstantDescs.CD_String;
    private static final ClassDesc FLOAT = ConstantDescs.CD_float;
    private static final MethodTypeDesc ICON_BUTTON = MethodTypeDesc.ofDescriptor(
        "(Lkotlin/jvm/functions/Function0;Landroidx/compose/ui/Modifier;Z"
        + "Landroidx/compose/material3/IconButtonColors;"
        + "Landroidx/compose/foundation/interaction/MutableInteractionSource;"
        + "Landroidx/compose/ui/graphics/Shape;Lkotlin/jvm/functions/Function2;"
        + "Landroidx/compose/runtime/Composer;II)V");

    /** bytes parcheados (null si no se pudo nada) y que ganchos entraron. */
    record Result(byte[] bytes, boolean episode, boolean button) {
    }

    private PlayerPatcher() {
    }

    static void apply() {
        try {
            ClassLoader loader = ClassLoader.getSystemClassLoader();
            checkDependencies(loader);
            Result result = patch(read(loader), classFile(loader));
            if (result.bytes() != null) {
                List<VerifyError> errors = classFile(loader).verify(result.bytes());
                if (!errors.isEmpty()) {
                    AppLog.write("Parche descartado, no pasa la verificacion: " + errors.getFirst().getMessage());
                    return;
                }
                PresenceAnchor.define(result.bytes());
            }
            AppLog.write("Gancho de episodio: " + (result.episode() ? "ok" : "no encontrado")
                + ", boton de Discord: " + (result.button() ? "ok" : "no encontrado"));
        } catch (Throwable error) {
            AppLog.write("No se parcheo el reproductor (la app sigue normal): " + error);
        }
    }

    /** Lo que DiscordToggle usa de Compose; si algo cambio, mejor no insertar nada. */
    private static void checkDependencies(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> buttons = Class.forName("androidx.compose.material3.IconButtonKt", false, loader);
        boolean found = false;
        for (var method : buttons.getMethods()) {
            found |= method.getName().equals("IconButton") && java.lang.invoke.MethodType
                .methodType(method.getReturnType(), method.getParameterTypes())
                .toMethodDescriptorString().equals(ICON_BUTTON.descriptorString());
        }
        if (!found) {
            throw new NoSuchMethodException("IconButton cambio de forma");
        }
        Class<?> composer = Class.forName("androidx.compose.runtime.Composer", false, loader);
        composer.getMethod("startReplaceGroup", int.class);
        composer.getMethod("endReplaceGroup");
        Class<?> modifier = Class.forName("androidx.compose.ui.Modifier", false, loader);
        Class<?> bitmap = Class.forName("androidx.compose.ui.graphics.ImageBitmap", false, loader);
        Class.forName("androidx.compose.material3.IconKt", false, loader).getMethod("Icon-ww6aTOc",
            bitmap, String.class, modifier, long.class, composer, int.class, int.class);
        Class.forName("androidx.compose.foundation.layout.SizeKt", false, loader)
            .getMethod("size-3ABfNKs", modifier, float.class);
    }

    private static byte[] read(ClassLoader loader) throws IOException {
        String path = TARGET.replace('.', '/') + ".class";
        // Un presence.jar viejo trae su propia copia de la clase: esa no cuenta
        for (URL url : Collections.list(loader.getResources(path))) {
            String from = url.toString();
            if (!from.contains("/presence.jar!") && !from.contains("/presencia.jar!")) {
                try (InputStream in = url.openStream()) {
                    return in.readAllBytes();
                }
            }
        }
        throw new IOException("la app ya no tiene " + TARGET);
    }

    private static ClassFile classFile(ClassLoader loader) {
        return ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
            ClassHierarchyResolver.ofResourceParsing(loader).orElse(ClassHierarchyResolver.defaultResolver())));
    }

    static Result patch(byte[] original, ClassFile classFile) {
        ClassModel model = classFile.parse(original);
        MethodModel player = only(model.methods().stream().filter(PlayerPatcher::isPlayer).toList());
        MethodModel topBar = only(model.methods().stream().filter(PlayerPatcher::isTopBar).toList());
        long buttons = topBar == null || topBar.code().isEmpty() ? 0
            : topBar.code().get().elementStream().filter(PlayerPatcher::isIconButton).count();
        boolean episode = player != null;
        boolean button = buttons > 0;
        if (!episode && !button) {
            return new Result(null, false, false);
        }

        ClassTransform transform = (builder, element) -> {
            if (episode && element instanceof MethodModel method && same(method, player)) {
                builder.transformMethod(method, MethodTransform.transformingCode(episodeHook()));
            } else if (button && element instanceof MethodModel method && same(method, topBar)) {
                builder.transformMethod(method, MethodTransform.transformingCode(buttonHook(method, buttons)));
            } else {
                builder.with(element);
            }
        };
        return new Result(classFile.transformClass(model, transform), episode, button);
    }

    /** CommonPlayerControls(PlaybackState, String animeName, int episodeNumber, ...) */
    private static boolean isPlayer(MethodModel method) {
        String name = method.methodName().stringValue();
        List<ClassDesc> params = method.methodTypeSymbol().parameterList();
        return (name.equals("CommonPlayerControls") || name.startsWith("CommonPlayerControls-"))
            && params.size() > 2 && params.get(0).equals(STATE) && params.get(1).equals(STRING)
            && params.get(2).descriptorString().equals("I");
    }

    /** La barra superior; su unico parametro float es la escala de la interfaz. */
    private static boolean isTopBar(MethodModel method) {
        String name = method.methodName().stringValue();
        return (name.equals("CommonControlsTopBar") || name.startsWith("CommonControlsTopBar-"))
            && method.methodTypeSymbol().parameterList().stream().filter(FLOAT::equals).count() == 1;
    }

    private static boolean isIconButton(CodeElement element) {
        return element instanceof InvokeInstruction call
            && call.owner().asSymbol().equals(ICON_BUTTONS)
            && call.name().equalsString("IconButton")
            && call.typeSymbol().equals(ICON_BUTTON);
    }

    private static CodeTransform episodeHook() {
        return new CodeTransform() {
            @Override
            public void atStart(CodeBuilder code) {
                code.aload(1).iload(2).invokestatic(TOGGLE, "nowPlaying",
                    MethodTypeDesc.ofDescriptor("(Ljava/lang/String;I)V"));
            }

            @Override
            public void accept(CodeBuilder code, CodeElement element) {
                code.with(element);
            }
        };
    }

    /** Cambia el ULTIMO IconButton de la barra por uno que dibuja tambien el de Discord al lado. */
    private static CodeTransform buttonHook(MethodModel topBar, long total) {
        int slot = 0;
        for (ClassDesc param : topBar.methodTypeSymbol().parameterList()) {
            if (param.equals(FLOAT)) {
                break;
            }
            String type = param.descriptorString();
            slot += type.equals("J") || type.equals("D") ? 2 : 1;
        }
        int scaleSlot = slot;
        int[] seen = {0};
        return new CodeTransform() {
            @Override
            public void atStart(CodeBuilder code) {
                code.fload(scaleSlot).invokestatic(TOGGLE, "scale", MethodTypeDesc.ofDescriptor("(F)V"));
            }

            @Override
            public void accept(CodeBuilder code, CodeElement element) {
                if (isIconButton(element) && ++seen[0] == total) {
                    code.invokestatic(TOGGLE, "lastTopBarButton", ICON_BUTTON);
                } else {
                    code.with(element);
                }
            }
        };
    }

    private static boolean same(MethodModel a, MethodModel b) {
        return a.methodName().equals(b.methodName()) && a.methodType().equals(b.methodType());
    }

    private static MethodModel only(List<MethodModel> methods) {
        return methods.size() == 1 ? methods.getFirst() : null;
    }

    /** compilar.bat lo usa para avisar antes de repartir un plugin que no encaja con la app instalada. */
    public static void main(String[] args) throws Exception {
        ClassLoader loader = ClassLoader.getSystemClassLoader();
        checkDependencies(loader);
        Result result = patch(read(loader), classFile(loader));
        if (!result.episode() || !result.button()
                || !classFile(loader).verify(result.bytes()).isEmpty()) {
            System.out.println("AVISO: la app cambio. episodio=" + result.episode() + " boton=" + result.button()
                + ". Revisa PlayerPatcher.java");
            System.exit(1);
        }
        System.out.println("OK: el plugin encaja con la app instalada.");
    }
}
