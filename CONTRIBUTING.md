# Contribuir a Axiom

¡Gracias por tu interés en mejorar Axiom! Este proyecto se distribuye bajo **GNU AGPL v3.0 o posterior** (`AGPL-3.0-or-later`). Al enviar una contribución, aceptas que se publique bajo esa misma licencia y te comprometes a mantener los avisos de copyright, licencias de terceros y atribuciones existentes.

Revisa también el [Código de conducta](CODE_OF_CONDUCT.md) y la [Política de seguridad](SECURITY.md).

## Alcance y enfoque

Para aprovechar mejor el tiempo de revisión:

- **Recomendado:** correcciones de errores acotadas y reproducibles, mejoras de estabilidad/rendimiento, pruebas automatizadas, accesibilidad y documentación precisa.
- **Discute antes de programar:** nuevas funciones grandes, cambios de arquitectura, migraciones de base de datos, nuevos motores de lectura o integraciones con servicios externos. Abre primero una [solicitud de función](.github/ISSUE_TEMPLATE/feature_request.md) para acordar el diseño y el alcance.
- **Cambios pequeños y enfocados:** una PR debe resolver un único problema. Evita mezclar reformateos masivos o refactorizaciones ajenas con cambios funcionales.

## Ramas y commits

1. Crea una rama descriptiva desde `main`:
   - `feat/<descripcion-corta>`
   - `fix/<descripcion-corta>`
   - `docs/<descripcion-corta>`
   - `refactor/<descripcion-corta>`
   - `test/<descripcion-corta>`
2. Usa mensajes de commit claros e imperativos (se recomienda estilo *Conventional Commits*, p. ej. `fix(reader): preserve zoom anchor on double page`).
3. **Nunca** incluyas `local.properties`, claves, tokens, `google-services.json`, datos personales, libros, bases de datos, capturas privadas, APKs ni artefactos de compilación.
4. No publiques tags de versión (`v*`) desde una PR.

## Requisitos y comprobaciones antes de abrir una PR

Requisitos de compilación local:

- **JDK 25** (CI usa Temurin 25).
- **Android SDK** Platform `37.0` y Build Tools `36.0.0`.
- **Android NDK** `27.0.12077973` y **CMake** `3.22.1`.
- **Gradle Wrapper** incluido (`9.7.1`); no hace falta Gradle global.

Configura la ruta del SDK en `local.properties` (ignorado por Git) o desde Android Studio SDK Manager.

Ejecuta lo que corresponda a tu cambio desde la raíz del repositorio:

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleDebugAndroidTest
```

En Windows usa `gradlew.bat`.

### Pruebas instrumentadas en dispositivo o emulador

Selecciona y autoriza explícitamente el número de serie (`SERIAL`) del dispositivo que quieras usar. **No** enumeres dispositivos ajenos ni uses tareas Gradle `connected...` o `install...`, ya que podrían dirigirse a un dispositivo distinto:

```bash
adb -s SERIAL install app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s SERIAL shell am instrument -w org.readera.openreadera.test/androidx.test.runner.AndroidJUnitRunner
```

Requisitos específicos por área:

- **Persistencia / Room:** conserva o actualiza los esquemas en `app/schemas/` y añade pruebas de migración sin pérdida de datos.
- **Código nativo (C++/JNI/`libmobi`):** revisa compatibilidad con NDK `27.0.12077973` / CMake `3.22.1` y pruebas de conversión.
- **Interfaz (Compose):** adjunta capturas sintéticas de antes y después (sin libros privados, cuentas ni barra de notificaciones con datos personales).
- **Licencias:** no elimines ni modifiques avisos de `libmobi`, `miniz` ni la insignia de atribución de Google Translate.

## Uso de herramientas de IA

Se permite utilizar asistentes de IA como apoyo, pero la persona que abre la PR es **totalmente responsable** del código enviado:

- Indica brevemente en la descripción de la PR si has usado asistencia de IA.
- Revisa, comprende y prueba manualmente cada línea generada antes de enviarla.
- No envíes PRs masivas ni sin verificar.

## Proceso de Pull Request

1. Completa la plantilla de PR explicando **qué** cambia, **por qué**, **cómo se probó** y los **riesgos o límites conocidos**.
2. Enlaza la incidencia relacionada (`Closes #123` cuando proceda).
3. Incluye la salida resumida de las comprobaciones ejecutadas y explica cualquier prueba omitida.
4. Espera a que **CI esté en verde** y a la revisión del mantenedor antes de integrar.

## Informes de seguridad y privacidad

No publiques vulnerabilidades, credenciales, libros, capturas privadas ni bases de datos en incidencias o PRs públicas. Sigue los pasos de reporte privado en [SECURITY.md](SECURITY.md).
