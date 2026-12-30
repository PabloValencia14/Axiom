# Política de seguridad

La privacidad y la seguridad de los documentos locales de quienes usan Axiom son prioritarias.

## Versiones soportadas

| Versión | Estado |
| :--- | :--- |
| Última release en `main` (`v1.5.x`) | Soportada |
| Versiones anteriores | Sin soporte de seguridad; actualiza a la última release |

## Cómo reportar una vulnerabilidad

**No** publiques vulnerabilidades, tokens, claves, libros, bases de datos, registros sin redactar ni capturas con datos personales en incidencias o pull requests públicas.

1. Usa **Report a vulnerability** en la pestaña **Security** de GitHub ([abrir aviso privado](https://github.com/PabloValencia14/Axiom/security/advisories/new)).
2. Si esa opción no estuviera disponible, contacta de forma privada al mantenedor mediante el correo de seguridad publicado en su perfil de GitHub.
3. Incluye:
   - Componente afectado (lector, conversión nativa, Drive, IA, OpenAlex, OCR, etc.).
   - Impacto estimado.
   - Pasos mínimos de reproducción o prueba de concepto **sin datos de terceros**.

No existe un SLA de respuesta garantizado, pero se revisarán los avisos tan pronto como sea posible.

## Alcance y credenciales

- Si una credencial personal (OpenRouter, Google Drive, ChatGPT, keystore) quedó expuesta, **revócala primero** con su proveedor antes de enviar el reporte.
- No incluyas secretos reales, archivos privados ni bases de datos de biblioteca en ningún informe.
