# Limpiar caché + activación guiada — Plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Que Macro Toques recorra las apps instaladas por el usuario y, en cada una, toque Forzar detención → Aceptar → Almacenamiento → Borrar caché, y que al abrir la app sin el servicio activo lleve al usuario directo a activarlo.

**Architecture:** Reglas puras (normalizar textos, decidir qué apps limpiar) en `CleanRules.java`, testeables en JVM. Máquina de estados `CacheCleaner.java` que corre dentro de `MacroService`: abre `ACTION_APPLICATION_DETAILS_SETTINGS`, sondea el árbol de accesibilidad cada 80 ms y hace `ACTION_CLICK` sobre nodos encontrados por texto o id. UI en `MainActivity`: botón "Limpiar caché de apps" con lista de exclusiones y redirección automática a Accesibilidad.

**Tech Stack:** Java puro, framework Android (minSdk 24, targetSdk 34), sin dependencias. Build por GitHub Actions existente.

**Spec:** diseño aprobado en el chat del 09/12/2026 (resumen abajo).

## Global Constraints
- Sin dependencias nuevas; solo APIs del framework.
- Solo apps sin `FLAG_SYSTEM`; nunca la propia app, el launcher por defecto ni el teclado por defecto.
- Textos de botones en español e inglés, sin depender de mayúsculas/acentos.
- Volumen ‑ cancela la limpieza en curso.
- Un fallo en una app no corta la tanda: se registra y se sigue.

## Review Focus
1. "Forzar detención" deshabilitado (app ya detenida) → saltear ese paso, seguir con caché.
2. "Almacenamiento" fuera de pantalla → desplazar la lista hasta 4 veces antes de rendirse.
3. "Borrar caché" deshabilitado (caché en 0) → contar como OK, no como fallo.
4. El usuario toca algo o cambia de app en medio → timeout por paso (2,5 s) y se sigue con la próxima.
5. Servicio desactivado tras actualizar la app → la redirección automática al abrir lo cubre.

---

### Task 1: Reglas puras (`CleanRules`)
**Files:** Create `app/src/main/java/com/golden/macrotoques/CleanRules.java`, Test `app/src/test/java/com/golden/macrotoques/CleanRulesTest.java` (runner con `main`, sin JUnit).
**Produces:** `static String normalize(CharSequence)`, `static boolean matchesAny(CharSequence, String[])`, `static boolean shouldClean(String pkg, boolean isSystem, Set<String> neverTouch, Set<String> excluded)`, constantes `FORCE_STOP`, `STORAGE`, `CLEAR_CACHE`, `CONFIRM`.
- [ ] Tests: `normalize("Borrar Caché ")=="borrar cache"`; `matchesAny("Almacenamiento", STORAGE)`; `!matchesAny("12 MB usados en Almacenamiento interno", STORAGE)`; `matchesAny("Force stop", FORCE_STOP)`; `shouldClean` falso para sistema/neverTouch/excluded.
- [ ] Correr (falla), implementar, correr (pasa), commit.

### Task 2: `CacheCleaner` + integración en `MacroService`
**Files:** Create `CacheCleaner.java`; Modify `MacroService.java` (estado CLEANING, Volumen ‑, texto del panel), `accessibility_config.xml` (`canRetrieveWindowContent=true`, `flagRetrieveInteractiveWindows`), `strings.xml` (descripción), `AndroidManifest.xml` (`QUERY_ALL_PACKAGES`).
**Produces:** `MacroService.startCacheClean(List<String> pkgs)`, `boolean isBusy()` incluye limpieza; al terminar abre `MainActivity` con `EXTRA_CLEAN_SUMMARY`.
- [ ] Compilar contra android.jar API 34 sin errores; commit.

### Task 3: UI y activación guiada en `MainActivity`
**Files:** Modify `MainActivity.java`, `README.md`, `AppLog.BuildConfigLite`, `app/build.gradle` (versión 1.2 / code 3).
- [ ] Botón "🧹 Limpiar caché de apps" → diálogo multi-selección (marcadas = se limpian; desmarcadas se recuerdan como excluidas) → Empezar.
- [ ] `onResume`: si el servicio está apagado, abrir activación una vez por apertura (detalle del servicio → fallback lista resaltada) + aviso con el camino en Samsung.
- [ ] Mostrar resumen al volver. Compilar, commit.
