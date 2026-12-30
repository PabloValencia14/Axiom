<div align="center">

<img src="app/src/main/res/drawable-nodpi/axiom_launcher_mark.png" alt="Axiom logo" width="112" />

# Axiom

**Lector Android de código abierto para libros, cómics y papers académicos.**

Biblioteca y progreso locales · EPUB, PDF, CBZ, DOCX, FB2, TXT/MD y conversión MOBI · Anotaciones con stylus · Referencias bibliográficas · OCR y traducción local · Asistente de IA opcional.

<p>
  <a href="https://github.com/PabloValencia14/Axiom/releases/latest">
    <img src="https://img.shields.io/badge/release-v1.5.17-1d4ed8?style=flat-square" alt="Versión 1.5.17" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/licencia-AGPL--3.0--or--later-2563eb?style=flat-square" alt="Licencia AGPL-3.0-or-later" />
  </a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin y Jetpack Compose" />
</p>

<p>
  <a href="#caracter%C3%ADsticas">Características</a> ·
  <a href="#capturas">Capturas</a> ·
  <a href="#instalaci%C3%B3n">Instalación</a> ·
  <a href="#datos-y-privacidad">Privacidad</a> ·
  <a href="#documentaci%C3%B3n">Documentación</a> ·
  <a href="#contribuir">Contribuir</a> ·
  <a href="#licencia">Licencia</a> ·
  <a href="#marcas-y-forks">Marcas y forks</a>
</p>

</div>

---

Axiom prioriza el almacenamiento local, la lectura cómoda en **tablet y smartphone** y el rigor técnico en documentos PDF científicos y literarios.

## Características

- **Biblioteca local:** organiza tus libros por *Todos*, *Autores*, *Series*, *Colecciones*, *Formatos* y *Carpetas*, con búsqueda, filtros, estados de lectura (*Para leer*, *Leyendo ahora*, *Leídos*, *Favoritos*) y papelera segura.
- **Lector adaptable:** experiencia cuidada tanto en tablet como en móvil, vista de página simple o doble página, temas claro/oscuro, controles modulares flotantes y bloqueo de rotación.
- **Papers académicos:** búsqueda en **arXiv** por título, autor o tema, descarga directa de PDFs, resolución local de citas y bibliografía, y apertura opcional de papers públicos vía **OpenAlex / arXiv / DOI**.
- **Herramientas PDF y escáner:** gestión de páginas en una copia no destructiva, escáner de documentos, OCR latino buscable, exportación a texto/imagen y firmas visuales gráficas.
- **Cómics y manga:** búsqueda en catálogo, filtrado de capítulos por idioma (español/inglés/todos) y lectura directa en formato **CBZ**.
- **Citas, notas y stylus:** subrayados, marcadores, diario de lectura vinculado a cada libro y escritura a mano con stylus.
- **Traducción integrada:** traducción completa **local** (ML Kit) tras descargar el modelo de idioma —conservando la estructura en PDF— y modo opcional en línea.
- **Voz y estadísticas:** lectura en voz alta (TTS), diario de sesiones, racha, metas diarias y gráficos semanales.
- **Explorar (OPDS):** navegación y descarga desde catálogos OPDS externos.
- **Sincronización e IA opcionales:** copia de seguridad en **Google Drive** y asistente de preguntas con citas de página mediante **ChatGPT** u **OpenRouter** (con permiso explícito por documento).
- **Código abierto y gratuito:** licencia `AGPL-3.0-or-later`, sin anuncios ni suscripciones.

Consulta la [guía detallada de funcionalidades](docs/features.md) para ver cómo funciona cada módulo y sus detalles técnicos.

## Capturas

### Tablet (horizontal)

| Inicio | Biblioteca |
| :---: | :---: |
| <img src="docs/assets/tablet-home.png" alt="Axiom Inicio en tablet horizontal" width="100%" /> | <img src="docs/assets/tablet-library.png" alt="Axiom Biblioteca en tablet horizontal" width="100%" /> |

| Lector (doble página · tema claro) | Lector (doble página · tema oscuro) |
| :---: | :---: |
| <img src="docs/assets/tablet-reader-light.png" alt="Axiom Lector claro en tablet horizontal" width="100%" /> | <img src="docs/assets/tablet-reader-dark.png" alt="Axiom Lector oscuro en tablet horizontal" width="100%" /> |

| Citas y notas | Estadísticas de lectura |
| :---: | :---: |
| <img src="docs/assets/tablet-notes.png" alt="Axiom Citas y notas en tablet horizontal" width="100%" /> | <img src="docs/assets/tablet-stats.png" alt="Axiom Estadísticas en tablet horizontal" width="100%" /> |

| Explorar (OPDS y catálogos) | Ajustes |
| :---: | :---: |
| <img src="docs/assets/tablet-explore.png" alt="Axiom Explorar en tablet horizontal" width="100%" /> | <img src="docs/assets/tablet-settings.png" alt="Axiom Ajustes en tablet horizontal" width="100%" /> |

### Smartphone

| Inicio | Biblioteca | Lector | Citas y notas | Explorar |
| :---: | :---: | :---: | :---: | :---: |
| <img src="docs/assets/phone-home.png" alt="Axiom Inicio en móvil" width="100%" /> | <img src="docs/assets/phone-library.png" alt="Axiom Biblioteca en móvil" width="100%" /> | <img src="docs/assets/phone-reader.png" alt="Axiom Lector en móvil" width="100%" /> | <img src="docs/assets/phone-notes.png" alt="Axiom Citas y notas en móvil" width="100%" /> | <img src="docs/assets/phone-explore.png" alt="Axiom Explorar en móvil" width="100%" /> |

## Instalación

Descarga la última versión desde [GitHub Releases](https://github.com/PabloValencia14/Axiom/releases/latest) (requiere **Android 7.0 / API 24 o superior**).

### ¿Qué archivo debo descargar?

| Archivo | Cuándo usarlo |
| :--- | :--- |
| `Axiom-vX.Y.Z-universal.apk` | Compatible con cualquier arquitectura Android; recomendada si no sabes cuál elegir. |
| `Axiom-vX.Y.Z-arm64-v8a.apk` | Mayoría de móviles y tablets modernas (descarga más ligera). |
| `Axiom-vX.Y.Z-armeabi-v7a.apk` | Dispositivos ARM de 32 bits más antiguos. |
| `Axiom-vX.Y.Z-x86_64.apk` | Emuladores y dispositivos x86_64. |

Verifica la integridad del archivo descargado comparando su hash con `SHA256SUMS.txt` antes de instalarlo.

## Datos y privacidad

Axiom es **local-first**: tu biblioteca, progreso, notas, marcadores, trazos y conversaciones se almacenan en el dispositivo y los tokens de integración se cifran con **Android Keystore**. No incluye rastreadores ni servidores propios.

| Función | Procesamiento | Datos enviados / Notas |
| :--- | :--- | :--- |
| Lectura, biblioteca, notas, citas locales y OCR | Local | Ningún envío externo. OCR latino incluido (no garantiza alfabetos no latinos). |
| Escáner de documentos | Local (ML Kit) | Puede obtener componentes a través de Google Play Services. |
| Traducción completa (predeterminada) | Local (ML Kit) | Requiere descargar modelos de idioma la primera vez; después procesa en el dispositivo. |
| Traducción de página / modo en línea | Remoto | Envía el texto a Google Translate. Un HTTP 429 cancela la exportación sin publicar copias parciales. |
| *Abrir paper completo* desde una cita | Remoto (al pulsar) | Envía solo el título o identificador (arXiv/DOI) a [OpenAlex](https://help.openalex.org/api/) o al enlace HTTPS público; nunca envía el PDF abierto. Límite: 100 MB. |
| Google Drive / Catálogos OPDS | Remoto (opcional) | Solo cuando se configuran y activan. La autorización de Drive está ligada a la cuenta. |
| Asistente de IA (ChatGPT / OpenRouter) | Remoto (opcional) | Solo tras consentimiento explícito por documento. OpenRouter recibe solo fragmentos en documentos largos. |

### Compatibilidad de formatos

| Formato | Estado | Notas |
| :--- | :---: | :--- |
| **EPUB** | Completo | Límites de seguridad: 2 MiB/miembro descomprimido, 16 MiB acumulados, 10.000 entradas y 2.000 elementos de *spine*. |
| **PDF** | Completo | Citas/bibliografía local (últimas 80 páginas / 1 M caracteres), OCR latino, traducción nativa preservando estructura y edición no destructiva. |
| **CBZ** | Completo | Controles de página fija (sin reflujo EPUB). |
| **TXT / Markdown / FB2 / DOCX** | Completo | Lectura fluida y traducción nativa (DOCX conserva estructura y recursos, aunque puede repaginarse). |
| **MOBI / AZW / AZW3** | Conversión local | Solo archivos **sin DRM**; conversión explícita a EPUB mediante `libmobi` vendorizado. No se elimina ni evade DRM. |
| **CBR, DOC, RTF, DJV/DJVU, CHM** | No implementado | Reconocidos por la aplicación, pero sin motor de lectura en esta versión. |

### Límites conocidos

- **Límites de archivo:** documentos 256 MiB, portadas 8 MiB, *snapshots* 16 MiB, páginas de catálogo 4 MiB.
- **Traducción automática:** puede contener errores y requiere revisión; en PDF, fuentes Type3, texto vertical, transparencias o colisiones junto a fórmulas provocan un rechazo explícito sin recortar texto ni publicar resultados parciales.
- **Escaneo automático de biblioteca:** conserva metadatos, anotaciones y papelera; se limita a una ejecución cada 30 s al reanudar la app (la actualización manual es inmediata).
- **Firmas PDF:** marca visual en una copia; sin certificado ni validación criptográfica.

> [!CAUTION]
> **Privacidad en issues y PRs:** no publiques libros, claves, bases de datos, registros sin redactar, capturas privadas ni datos personales.

## Documentación

- [Guía de funcionalidades (docs/features.md)](docs/features.md)
- [Historial de cambios (CHANGELOG.md)](CHANGELOG.md)
- [Guía de contribución y compilación local (CONTRIBUTING.md)](CONTRIBUTING.md)
- [Código de conducta (CODE_OF_CONDUCT.md)](CODE_OF_CONDUCT.md)
- [Política de seguridad y reporte privado (SECURITY.md)](SECURITY.md)

## Contribuir

Las correcciones pequeñas y bien acotadas tienen mayor probabilidad de integrarse rápido. Para funciones grandes o cambios de arquitectura, abre antes una incidencia para acordar el enfoque.

- Lee [CONTRIBUTING.md](CONTRIBUTING.md) antes de informar de un fallo o abrir una pull request (incluye los requisitos de compilación y pruebas).
- Revisa nuestro [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
- Para vulnerabilidades de seguridad, sigue el proceso privado de [SECURITY.md](SECURITY.md).

## Licencia

El código propio de este repositorio se distribuye bajo la licencia **GNU Affero General Public License v3.0 o posterior** (`AGPL-3.0-or-later`). Consulta [LICENSE](LICENSE).

Avisos de terceros:

- `libmobi` (`app/src/main/cpp/third_party/libmobi/`) conserva **LGPL-3.0-or-later** y sus avisos incluidos.
- El conversor y su aviso conservan la licencia indicada en su fuente; `miniz` incluye aviso de dominio público.
- Las dependencias Gradle mantienen sus respectivas licencias.
- La insignia `google_translate_attribution.png` procede del [paquete oficial de atribución de Google Translate](https://docs.cloud.google.com/translate/attribution), se conserva sin modificar y está sujeta a sus directrices de marca.

## Marcas y forks

La licencia AGPL cubre **únicamente el código fuente**. No otorga derechos sobre el nombre **Axiom** ni sobre su icono o marca.

Si distribuyes un *fork* o una compilación derivada:

- **Usa tu propia marca:** sustituye el nombre **Axiom**, el `applicationId` y el icono en cualquier publicación, repositorio derivado o listado.
- **Deja claro que no es oficial:** indica explícitamente que tu proyecto es una versión no oficial y que no está afiliado ni respaldado por este repositorio.
