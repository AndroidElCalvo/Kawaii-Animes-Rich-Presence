package com.darkdeveloper.kawaiianimes.ui.player.screen;

import java.lang.invoke.MethodHandles;

/** Vive en el paquete del reproductor solo para poder definir alli la clase parcheada. */
public final class PresenceAnchor {
    private PresenceAnchor() {
    }

    public static void define(byte[] bytes) throws IllegalAccessException {
        MethodHandles.lookup().defineClass(bytes);
    }
}
