package com.golden.cachecleaner;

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

    /**
     * Botón de confirmación del diálogo de "Forzar detención" (respaldo: primero se busca
     * android:id/button1). No incluye "forzar detención" porque coincidiría con el botón
     * de la barra que queda debajo del diálogo.
     */
    public static final String[] CONFIRM = {"aceptar", "ok", "detener", "si"};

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
     * ¿El texto de pantalla corresponde al nombre de la app? Sirve para confirmar que la ficha
     * abierta es la de esta app y no la anterior. Acepta títulos recortados con "…".
     */
    public static boolean labelMatches(CharSequence screenText, String label) {
        String s = normalize(screenText);
        String l = normalize(label);
        if (s.isEmpty() || l.isEmpty()) return false;
        if (s.equals(l)) return true;
        if (s.endsWith("…") || s.endsWith("...")) {
            String head = s.replaceAll("(…|\\.\\.\\.)$", "").trim();
            return head.length() >= 3 && l.startsWith(head);
        }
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
