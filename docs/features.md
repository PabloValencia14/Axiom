# Guía de funcionalidades de Axiom

Este documento amplía el resumen de [README.md](../README.md) con el detalle de cada área de la aplicación, cómo funcionan las integraciones opcionales y las especificaciones técnicas relevantes.

---

## 1. Biblioteca local

- Organización por **Todos**, **Autores**, **Series**, **Colecciones**, **Formatos** y **Carpetas**.
- Estados de lectura (**Para leer**, **Leyendo ahora**, **Leídos**, **Favoritos**) y **papelera segura**.
- Búsqueda, filtrado y ordenamiento ejecutados fuera del hilo principal para mantener fluidez en bibliotecas grandes.
- Escaneo automático de carpetas al reanudar la app (limitado a una ejecución cada 30 s; la actualización manual es inmediata) que conserva metadatos, anotaciones y el estado de la papelera.

## 2. Lector adaptable

- Navegación adaptativa pensada para tablet y móvil (`NavigationRail` en pantallas anchas, `NavigationBar` en smartphone).
- Modos de **página simple** y **doble página** en horizontal.
- Temas de lectura claros, oscuros y de alto contraste, controles accesibles (48 dp), barras modulares flotantes y bloqueo de movimiento/rotación.
- Caché compartida de páginas (32–128 MiB) para acelerar el paso de página y el zoom.
- Compatible con lectura de **EPUB**, **PDF**, **CBZ**, **TXT**, **Markdown**, **FB2** y **DOCX**, más conversión local explícita de **MOBI / AZW / AZW3 sin DRM** a EPUB (sin eliminar ni evadir DRM).

## 3. Papers académicos y citas

- Pantalla dedicada para **buscar artículos científicos en arXiv** por título, autor o tema, filtrar por disciplina, descargar el PDF con indicador de progreso y abrirlo directamente.
- **Resolución local de citas** numéricas y autor/año dentro de PDFs académicos y vista de la bibliografía final (analiza hasta las últimas 80 páginas / 1 M de caracteres).
- Acción opcional **Abrir paper completo** desde una cita: consulta únicamente el título o identificador (arXiv/DOI) en [OpenAlex](https://help.openalex.org/api/) o el enlace HTTPS público (límite de 100 MB) y nunca envía el PDF que estás leyendo.

## 4. Herramientas PDF y escáner

- **Gestor de páginas no destructivo:** permite eliminar o reorganizar páginas guardando el resultado en una copia sin alterar el archivo original.
- **OCR latino integrado:** genera una capa de texto buscable en documentos escaneados (el soporte de alfabetos no latinos no está garantizado).
- **Escáner de documentos** basado en ML Kit (puede descargar componentes mediante Google Play Services).
- **Firmas visuales PDF:** permite añadir una marca gráfica en una copia del PDF. **Importante:** son anotaciones visuales, no firmas criptográficas con certificado.
- **Exportación** de contenido a imagen o texto.

## 5. Cómics y manga

- Sección dedicada para **buscar cómics y manga** en catálogos externos.
- Filtro de capítulos por idioma (**Español**, **Inglés**, **Todos**).
- Descarga local y lectura directa en formato **CBZ** con controles de página fija.

## 6. Citas, notas, diario y stylus

- Subrayados, marcadores y notas vinculados al documento abierto, centralizados en la vista de **Citas y notas** / **Diario de lectura**.
- Soporte de **escritura a mano con stylus** sobre el documento.

## 7. Traducción integrada

- **Traducción completa local (predeterminada):** utiliza **ML Kit (Google Translate)** en el dispositivo, sin límite por párrafo una vez descargado el modelo de idioma.
- En **PDF**, reconstruye los párrafos nativos intentando conservar maquetación, gráficos vectoriales, imágenes, fórmulas y citas. Cuando detecta fuentes Type3, texto vertical, transparencias o colisiones junto a fórmulas, rechaza la operación explícitamente sin recortar texto ni publicar copias parciales.
- **Traducción de página / modo en línea (opcional):** envía el texto a Google Translate. Un error HTTP 429 cancela la exportación sin guardar resultados incompletos.
- La traducción automática puede contener errores y requiere revisión.

## 8. Lectura en voz alta y estadísticas

- **Voz (TTS):** lectura en voz alta del documento con cancelación limpia.
- **Estadísticas de lectura:** registro diario, racha actual, metas diarias y gráficos semanales de tiempo de lectura.

## 9. Explorar y catálogos OPDS

- Acceso a catálogos **OPDS** externos para explorar y descargar libros directamente a la biblioteca local (límite de 4 MiB por página de catálogo).

## 10. Sincronización opcional (Google Drive)

- Sincronización mediante **instantáneas (v4)** en tu propia cuenta de Google Drive, ligada a la cuenta autorizada.
- Conserva la identidad persistente de notas y marcadores junto con registros de borrado (*tombstones*) para evitar resurrecciones al sincronizar entre dispositivos.
- Agrupa solicitudes inmediatas durante 20 s para reducir tráfico y escrituras redundantes.

## 11. Asistente de IA opcional

- Permite hacer preguntas sobre el documento abierto con **citas de página**.
- Soporta **ChatGPT** ([Sign in with ChatGPT](https://developers.openai.com/siwc/token-sharing-open-source), sin clave API propia) y **OpenRouter** (con clave propia).
- Solicita consentimiento explícito antes del primer envío de cada documento. Con OpenRouter, en documentos largos se envían únicamente fragmentos relevantes.
- Las credenciales y tokens se almacenan cifrados mediante **Android Keystore**.

---

## Límites técnicos de referencia

- **Tamaño máximo:** documentos 256 MiB · portadas 8 MiB · *snapshots* de sincronización 16 MiB · páginas OPDS 4 MiB · descarga de paper desde cita 100 MB.
- **Seguridad EPUB:** 2 MiB por miembro descomprimido, 16 MiB acumulados, 10.000 entradas y 2.000 elementos de *spine*.
- **Formatos aún sin motor de lectura:** `CBR`, `DOC`, `RTF`, `DJV/DJVU`, `CHM` (reconocidos por la app, pero sin soporte de lectura en esta versión).
