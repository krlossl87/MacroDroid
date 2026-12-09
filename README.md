# Macro Toques (Android)

Graba tus toques, toques largos y deslizamientos en cualquier app y los guarda como perfiles reproducibles.
Java puro, sin dependencias. minSdk 24 (Android 7) · targetSdk 34.

## Obtener el APK

**Opción A — GitHub Actions (sin instalar nada):**
1. Subí esta carpeta a un repo de GitHub (puede ser privado).
2. Pestaña *Actions* → workflow "Build APK" (corre solo al hacer push).
3. Al terminar, descargá el artifact `MacroToques-apk` → `app-debug.apk`.

**Opción B — Android Studio:** File › Open › esta carpeta → Build › Build APK(s).

## Primer uso
1. Instalá el APK (permitir "fuentes desconocidas").
2. Abrí la app: si el servicio está apagado, te lleva sola a Accesibilidad. En Samsung: *Aplicaciones instaladas* › Macro Toques › activar.
   - Android 13+: si el interruptor está gris ("configuración restringida"), tocá en la app *¿El interruptor está gris?* (o Ajustes › Apps › Macro Toques › ⋮ › *Permitir configuración restringida*) y reintentá.
   - Al actualizar desde la 1.1, Android puede apagar el servicio porque ahora pide leer la pantalla: volvé a activarlo.
3. Aparece el panel flotante.

## Limpiar caché de apps (v1.2)
Botón **🧹 Limpiar caché de apps** → marcá las apps (se recuerdan las que desmarques) → *Empezar*.
Para cada app abre su ficha en Ajustes y toca **Forzar detención → Aceptar → Almacenamiento → Borrar caché**, sin coordenadas: busca los botones por su texto (español o inglés).
- Solo apps instaladas por vos. Nunca toca las del sistema, esta app, el launcher ni el teclado.
- **Volumen ‑** cancela. Al terminar muestra cuántas limpió y cuáles fallaron (detalle en *Registro*).
- Si Samsung cambia los textos en una actualización, los textos a buscar están en `CleanRules.java`.
- Tests de las reglas (sin Android): `javac -encoding UTF-8 -d out app/src/main/java/com/golden/macrotoques/CleanRules.java app/src/test/java/com/golden/macrotoques/CleanRulesTest.java && java -cp out com.golden.macrotoques.CleanRulesTest`

## Panel flotante
| Botón | Acción |
|---|---|
| ⠿ | arrastrar el panel |
| ● / ■ | empezar / terminar grabación (se guarda solo como "Macro dd/MM hh:mm:ss") |
| ▶ / ■ | reproducir el perfil elegido / detener |
| ☰ | elegir perfil |
| ✕ | ocultar panel |

**Volumen ‑** detiene una reproducción o una limpieza en curso.

## En la app
Tocá un perfil para: reproducir, configurar (nombre, repeticiones —0 = infinito—, velocidad, pausa entre repeticiones), duplicar, exportar a `.json` o eliminar. *Importar* carga `.json` exportados (sirve para pasar perfiles entre teléfonos).

## Cómo funciona / límites
- Al grabar se pone una capa transparente (tinte rojo) que captura el toque, lo registra y lo re-inyecta con `dispatchGesture` para que la app de abajo lo reciba. Por eso cada gesto llega a la app con un pequeño retraso (~su propia duración).
- Se graba un solo dedo (sin pellizcar/zoom). Botones físicos y teclado no se graban.
- Si la resolución cambia, las coordenadas se reescalan; conviene reproducir en la misma orientación en que se grabó.
- No pongas el panel encima de zonas que la macro toca: los toques reproducidos lo presionarían.
- Algunas apps bancarias o con `FLAG_SECURE` pueden ignorar gestos inyectados.
