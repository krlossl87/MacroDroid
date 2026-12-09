# Cache Cleaner (Android)

Recorre tus apps y en cada una toca **Forzar detención → Aceptar → Almacenamiento → Borrar caché** usando un servicio de accesibilidad (sin root). Busca los botones por su texto (español o inglés), no por coordenadas.

**APK:** Releases › `cache-cleaner` → `CacheCleaner.apk`. Firma fija (`app/cachecleaner.jks`): cada APK nuevo se instala encima del anterior.

## Uso
1. Instalá el APK y abrilo: si el servicio está apagado, te lleva a Accesibilidad (Samsung: *Aplicaciones instaladas* › Cache Cleaner › activar).
   Si el interruptor está gris: botón *¿El interruptor está gris?* › ⋮ › *Permitir configuración restringida*.
2. **🧹 Limpiar caché de apps** → desmarcá las que no (se recuerdan) → *Empezar*.
3. Para detener: tocar el cartel de arriba o Volumen ‑. Al final muestra cuántas limpió y cuáles fallaron (detalle en *Registro*).

Nunca toca apps del sistema, esta app, el launcher ni el teclado. Si una actualización de One UI cambia los textos, están en `CleanRules.java`.

Tests de reglas (sin Android): `javac -encoding UTF-8 -d out app/src/main/java/com/golden/cachecleaner/CleanRules.java app/src/test/java/com/golden/cachecleaner/CleanRulesTest.java && java -cp out com.golden.cachecleaner.CleanRulesTest`
