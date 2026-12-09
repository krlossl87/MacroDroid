package com.golden.cachecleaner;

import java.util.HashSet;
import java.util.Set;

/**
 * Tests de las reglas puras de limpieza. Sin JUnit (el proyecto no tiene dependencias):
 * se corren con javac/java, ver README.
 */
public class CleanRulesTest {
    private static int fails = 0;

    private static void check(String name, boolean cond) {
        System.out.println((cond ? "OK    " : "FALLA ") + name);
        if (!cond) fails++;
    }

    public static void main(String[] args) {
        check("normalize quita acentos, mayúsculas y espacios",
                "borrar cache".equals(CleanRules.normalize("  Borrar Caché ")));
        check("normalize colapsa espacios internos",
                "forzar detencion".equals(CleanRules.normalize("Forzar  detención")));
        check("normalize null -> vacío", "".equals(CleanRules.normalize(null)));

        check("Almacenamiento es STORAGE", CleanRules.matchesAny("Almacenamiento", CleanRules.STORAGE));
        check("Storage & cache es STORAGE", CleanRules.matchesAny("Storage & cache", CleanRules.STORAGE));
        check("el resumen del almacenamiento NO es STORAGE",
                !CleanRules.matchesAny("12 MB usados en Almacenamiento interno", CleanRules.STORAGE));
        check("Force stop es FORCE_STOP", CleanRules.matchesAny("Force stop", CleanRules.FORCE_STOP));
        check("Forzar detención es FORCE_STOP", CleanRules.matchesAny("Forzar detención", CleanRules.FORCE_STOP));
        check("Borrar caché es CLEAR_CACHE", CleanRules.matchesAny("Borrar caché", CleanRules.CLEAR_CACHE));
        check("Borrar datos NO es CLEAR_CACHE", !CleanRules.matchesAny("Borrar datos", CleanRules.CLEAR_CACHE));
        check("Aceptar es CONFIRM", CleanRules.matchesAny("ACEPTAR", CleanRules.CONFIRM));
        check("Cancelar NO es CONFIRM", !CleanRules.matchesAny("Cancelar", CleanRules.CONFIRM));
        check("el botón de la barra NO es CONFIRM",
                !CleanRules.matchesAny("Forzar detención", CleanRules.CONFIRM));
        check("labelMatches: igual", CleanRules.labelMatches("Spotify", "spotify"));
        check("labelMatches: título recortado con …", CleanRules.labelMatches("Mercado Pa…", "Mercado Pago"));
        check("labelMatches: otro nombre no", !CleanRules.labelMatches("Netflix", "Spotify"));
        check("labelMatches: texto corto no", !CleanRules.labelMatches("M", "Mercado Pago"));

        Set<String> never = new HashSet<>();
        never.add("com.golden.macrotoques");
        Set<String> excl = new HashSet<>();
        excl.add("com.whatsapp");
        check("app de usuario se limpia", CleanRules.shouldClean("com.spotify.music", false, never, excl));
        check("app del sistema no se limpia", !CleanRules.shouldClean("com.android.chrome", true, never, excl));
        check("la propia app no se limpia", !CleanRules.shouldClean("com.golden.macrotoques", false, never, excl));
        check("excluida no se limpia", !CleanRules.shouldClean("com.whatsapp", false, never, excl));
        check("paquete vacío no se limpia", !CleanRules.shouldClean("", false, never, excl));

        System.out.println(fails == 0 ? "\nTODO OK" : "\n" + fails + " FALLA(S)");
        if (fails > 0) System.exit(1);
    }
}
