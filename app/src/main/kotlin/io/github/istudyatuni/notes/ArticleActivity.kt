package io.github.istudyatuni.notes

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.lifecycleScope
import io.github.istudyatuni.notes.article.imageMimeType
import io.github.istudyatuni.notes.data.ArticlePreview
import io.github.istudyatuni.notes.ui.main.copyTextToClipboard
import io.github.istudyatuni.notes.ui.theme.RollingNotesTheme
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun openArticleUrl(context: Context, url: HttpUrl) {
  val uri = Uri.parse(url.toString())
  try {
    context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
  } catch (_: ActivityNotFoundException) {
    Toast.makeText(context, R.string.article_browser_failed, Toast.LENGTH_SHORT).show()
  }
}

class ArticleActivity : ComponentActivity() {
  companion object {
    fun open(context: Context, article: ArticlePreview) {
      context.startActivity(Intent(context, ArticleActivity::class.java)
        .putExtra("uuid", article.uuid).putExtra("url", article.url.toString()).putExtra("title", article.title))
    }
  }

  @OptIn(ExperimentalMaterial3Api::class)
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val uuid = UUID.fromString(intent.getStringExtra("uuid")).toString()
    val url = requireNotNull(intent.getStringExtra("url")).toHttpUrl()
    val heading = requireNotNull(intent.getStringExtra("title"))
    val app = application as NotesApplication
    val dir = File(app.articles.directory, uuid)
    lifecycleScope.launch {
      val content = try {
        withContext(Dispatchers.IO) { File(dir, "article.html").readText() }
      } catch (_: IOException) {
        Toast.makeText(this@ArticleActivity, R.string.article_read_failed, Toast.LENGTH_SHORT).show()
        finish()
        return@launch
      }
      setContent {
        RollingNotesTheme {
          var selectedLink by rememberSaveable { mutableStateOf<String?>(null) }
          var showSource by rememberSaveable { mutableStateOf(false) }
          val colors = MaterialTheme.colorScheme
          val html = remember { readerHtml(heading, content, colors, app.notesRepository.articleTabSize.value) }
          Scaffold(topBar = {
            TopAppBar(
              navigationIcon = {
                IconButton(onClick = { finish() }) {
                  Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close))
                }
              },
              title = { Text(url.host, maxLines = 1, overflow = TextOverflow.Ellipsis) },
              actions = {
                ReaderMenu(url, onViewSource = { showSource = true })
              },
            )
          }) { padding ->
            AndroidView(
              modifier = Modifier.fillMaxSize().padding(padding),
              factory = { context ->
                WebView(context).apply {
                  setBackgroundColor(colors.background.toArgb())
                  loadOfflineArticle(dir, html) { selectedLink = it.toString() }
                }
              },
              onRelease = WebView::destroy,
            )
          }
          if (showSource) ArticleSourceDialog(html, onDismiss = { showSource = false })
          selectedLink?.let { link ->
            ArticleLinkDialog(link, onDismiss = { selectedLink = null })
          }
        }
      }
    }
  }
}

@Composable
private fun ReaderMenu(url: HttpUrl, onViewSource: () -> Unit) {
  val context = LocalContext.current
  var expanded by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { expanded = true }) {
      Icon(Icons.Default.MoreVert, stringResource(R.string.article_options))
    }
    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
      DropdownMenuItem(
        text = { Text(stringResource(R.string.article_browser)) },
        leadingIcon = { Icon(Icons.Default.OpenInBrowser, null) },
        onClick = {
          expanded = false
          openArticleUrl(context, url)
        },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.article_view_source)) },
        leadingIcon = { Icon(Icons.Default.Code, null) },
        onClick = {
          expanded = false
          onViewSource()
        },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArticleSourceDialog(html: String, onDismiss: () -> Unit) {
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
  ) {
    Scaffold(topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onDismiss) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
          }
        },
        title = { Text(stringResource(R.string.article_source)) },
      )
    }) { padding ->
      SelectionContainer(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
          items((html.length + SOURCE_BLOCK_SIZE - 1) / SOURCE_BLOCK_SIZE) { index ->
            Text(
              articleSourceBlock(html, index),
              fontFamily = FontFamily.Monospace,
              style = MaterialTheme.typography.bodySmall,
            )
          }
        }
      }
    }
  }
}

// The extracted body can be one long line. Only lay out the visible blocks.
internal const val SOURCE_BLOCK_SIZE = 4096

internal fun articleSourceBlock(html: String, index: Int): String {
  fun boundary(offset: Int): Int = when {
    offset >= html.length -> html.length
    html[offset].isLowSurrogate() -> offset + 1
    else -> offset
  }
  return html.substring(boundary(index * SOURCE_BLOCK_SIZE), boundary((index + 1) * SOURCE_BLOCK_SIZE))
}

private const val LINK_PREVIEW_LIMIT = 120

internal fun articleLinkPreview(link: String): String {
  if (link.codePointCount(0, link.length) <= LINK_PREVIEW_LIMIT) return link
  return link.take(link.offsetByCodePoints(0, LINK_PREVIEW_LIMIT - 1)) + "…"
}

@Composable
private fun ArticleLinkDialog(link: String, onDismiss: () -> Unit) {
  val context = LocalContext.current
  val title = stringResource(R.string.article_link)
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(articleLinkPreview(link), maxLines = 5, overflow = TextOverflow.Ellipsis) },
    confirmButton = {
      TextButton(onClick = {
        copyTextToClipboard(context, title, link, R.string.article_link_copy_error)
        onDismiss()
      }) { Text(stringResource(R.string.copy)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

private const val READER_HOST = "articles.invalid"
private const val ARTICLE_URL = "https://$READER_HOST/article.html"
private val localImage = Regex("""/images/([0-9]{1,2})""")

internal fun WebView.loadOfflineArticle(directory: File, html: String, onLinkLongPress: (HttpUrl) -> Unit) {
  settings.apply {
    javaScriptEnabled = false
    allowFileAccess = false
    allowContentAccess = false
    blockNetworkLoads = true
    cacheMode = WebSettings.LOAD_NO_CACHE
  }
  val linkHandler = Handler(Looper.getMainLooper()) { message ->
    if (isAttachedToWindow) message.data.getString("url")?.toHttpUrlOrNull()?.let(onLinkLongPress)
    true
  }
  setOnLongClickListener {
    when (hitTestResult.type) {
      WebView.HitTestResult.SRC_ANCHOR_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
        // Ask for the anchor's href even when the hit target is a locally cached image.
        requestFocusNodeHref(linkHandler.obtainMessage())
        true
      }
      else -> false
    }
  }
  // Serve the document and its relative image URLs through the same offline client.
  webViewClient = OfflineArticleClient(directory, html)
  loadUrl(ARTICLE_URL)
}

private class OfflineArticleClient(private val directory: File, private val html: String) : WebViewClient() {
  override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
    if (request.isForMainFrame && request.hasGesture()) {
      request.url.toString().toHttpUrlOrNull()?.let { openArticleUrl(view.context, it) }
    }
    return true
  }

  override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
    val uri = request.url
    if (request.isForMainFrame && uri.toString() == ARTICLE_URL) {
      return WebResourceResponse("text/html", "UTF-8", html.byteInputStream())
    }
    val index = localImage.matchEntire(uri.path.orEmpty())?.groupValues?.get(1)
    if (index != null && uri.scheme == "https" && uri.authority == READER_HOST) {
      try {
        val file = File(directory, index)
        val header = ByteArray(12)
        file.inputStream().use { it.read(header) }
        imageMimeType(header)?.let { return WebResourceResponse(it, null, file.inputStream()) }
      } catch (_: IOException) {
        // Images may have been unavailable at download time.
      }
    }
    return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), null)
  }
}

private fun Color.css() = "#%06x".format(toArgb() and 0xffffff)

private fun readerHtml(title: String, body: String, colors: ColorScheme, tabSize: Int) = """
  <!doctype html>
  <html><head><meta charset="utf-8">
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; base-uri 'none'">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <style>
    body { margin: auto; padding: 8px 20px 48px; max-width: 42em; color: ${colors.onBackground.css()};
           font: 18px/1.6 sans-serif; overflow-wrap: anywhere }
    h1,h2,h3,h4 { line-height: 1.25 } h1 { font-size: 1.65em; margin-top: .5em }
    a { color: ${colors.primary.css()} } img { display: block; max-width: 100%; height: auto; margin: auto }
    figure { margin: 1em 0 } figcaption { font-size: .85em }
    blockquote { margin: 1em 0; padding-left: 1em; border-left: 3px solid ${colors.primary.css()} }
    pre,code { tab-size: $tabSize }
    pre,table { display: block; overflow-x: auto }
    pre { padding: .8em; border-radius: 12px; background: ${colors.surfaceContainerHigh.css()} }
    table { border-collapse: collapse } td,th { padding: .4em; border: 1px solid ${colors.primary.css()} }
  </style></head>
  <body dir="auto"><h1>${TextUtils.htmlEncode(title)}</h1>$body</body></html>
""".trimIndent()
