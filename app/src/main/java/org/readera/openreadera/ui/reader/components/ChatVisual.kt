package org.readera.openreadera.ui.reader.components

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.jsoup.Jsoup
import org.jsoup.safety.Safelist

private val visualTags = Safelist.none().addTags(
    "section", "div", "span", "article", "aside", "header", "footer", "main", "figure", "figcaption",
    "p", "strong", "b", "em", "i", "small", "br", "hr", "h1", "h2", "h3", "h4", "pre", "code",
    "ol", "ul", "li", "dl", "dt", "dd", "mark", "sub", "sup", "details", "summary",
    "table", "thead", "tbody", "tr", "td", "th", "caption", "progress", "meter"
).addAttributes(":all", "class", "id", "style", "title", "aria-label", "role")
    .addAttributes("details", "open").addAttributes("td", "colspan", "rowspan")
    .addAttributes("th", "colspan", "rowspan").addAttributes("progress", "value", "max")
    .addAttributes("meter", "value", "max", "min")

private fun Color.css() = "#%06x".format(toArgb() and 0xffffff)

internal fun visualDocument(source: String, colors: ColorScheme): String {
    val parsed = Jsoup.parse(source)
    val styles = parsed.select("style").joinToString("\n") { it.data() }.replace("<", "\\3c ")
    val body = Jsoup.clean(parsed.body().html(), visualTags)
    return """
        <!doctype html><html lang="es"><head>
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
        :root{--surface:${colors.surface.css()};--text:${colors.onSurface.css()};
          --primary:${colors.primary.css()};--container:${colors.surfaceContainerHigh.css()}}
        *{box-sizing:border-box}body{margin:12px;background:var(--surface);color:var(--text);
          font:15px/1.45 system-ui;overflow-wrap:anywhere}table{border-collapse:collapse;width:100%}
        th,td{border:1px solid ${colors.outlineVariant.css()};padding:6px}summary{cursor:pointer}
        $styles
        </style></head><body>$body</body></html>
    """.trimIndent()
}

@Composable
internal fun ChatVisual(source: String) {
    val colors = MaterialTheme.colorScheme
    val html = remember(source, colors) { visualDocument(source, colors) }
    var expanded by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Vista visual", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = { code = !code }) { Text(if (code) "Ver diseño" else "Ver código") }
            IconButton(onClick = { expanded = true }) { Icon(Icons.Default.Fullscreen, "Ampliar visualización") }
        }
        if (code) Text(source, Modifier.padding(12.dp), fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        else if (!expanded) VisualPage(html, Modifier.fillMaxWidth().height(300.dp))
    }
    if (expanded) Dialog(onDismissRequest = { expanded = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column {
                IconButton(onClick = { expanded = false }, modifier = Modifier.align(Alignment.End)) {
                    Icon(Icons.Default.Close, "Cerrar visualización")
                }
                VisualPage(html, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun VisualPage(html: String, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.apply {
                    javaScriptEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    blockNetworkLoads = true
                    domStorageEnabled = false
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest) = true
                }
            }
        },
        onRelease = { it.destroy() },
        update = { view ->
            if (view.tag != html) {
                view.tag = html
                view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
            }
        }
    )
}
