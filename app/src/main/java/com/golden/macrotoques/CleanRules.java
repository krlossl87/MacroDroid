package com.golden.macrotoques;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

/**
 * Reglas puras de la limpieza de caché (sin dependencias de Android, testeables en JVM).
 * Los textos se comparan normalizados (minúsculas, sin acentos, espacios colapsados)
 * y por igualdad exacta, para no confundir un botón con un resumen que lo menciona.
 */
public final class CleanRules {
    private CleanRules() {
    }

    /** Botón "Forzar detención" de la ficha de la app. */
    public static final String[] FORCE_STOP = {
            "forzar detencion", "forzar cierre", "forzar el cierre", "forzar detener",
            "force stop", "force close"};

    /** Fila "Almacenamiento" de la ficha de la app. */
    public static final String[] STORAGE = {
            "almacenamiento", "almacenamiento y cache", "almacenamiento y memoria cache",
            "storage", "storage & cache", "storage and cache"};

    /** Botón "Borrar caché" de la pantalla de almacenamiento. */
    public static final String[] CLEAR_CACHE = {
            "borrar cache", "limpiar cache", "eliminar cache", "vaciar cache",
            "borrar memoria cache", "limpiar memoria cache", "clear cache"};

    /** Botón de confirmación del diálogo de "Forzar detención". */
    public static final String[] CONFIRM = {
            "aceptar", "ok", "forzar detencion", "forzar cierre", "detener", "force stop"};

    public static String normalize(CharSequence s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toString(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replace(' ', ' ')
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .trim();
        return n;
    }

    public static boolean matchesAny(CharSequence text, String[] candidates) {
        String n = normalize(text);
        if (n.isEmpty()) return false;
        for (String c : candidates) if (n.equals(c)) return true;
        return false;
    }

    /**
     * @param neverTouch paquetes que nunca se tocan (esta app, launcher, teclado)
     * @param excluded   paquetes que el usuario desmarcó
     */
    public static boolean shouldClean(String pkg, boolean isSystem, Set<String> neverTouch, Set<String> excluded) {
        if (pkg == null || pkg.isEmpty() || isSystem) return false;
        if (neverTouch != null && neverTouch.contains(pkg)) return false;
        return excluded == null || !excluded.contains(pkg);
    }
}
