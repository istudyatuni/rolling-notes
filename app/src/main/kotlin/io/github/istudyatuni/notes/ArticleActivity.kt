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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import io.github.istudyatuni.notes.article.openArticleImage
import io.github.istudyatuni.notes.data.ArticlePreview
import io.github.istudyatuni.notes.ui.main.copyTextToClipboard
import io.github.istudyatuni.notes.ui.theme.RollingNotesTheme
import java.io.File
import java.io.IOException
import java.io.Serializable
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
        withContext(Dispatchers.IO) { prepareReaderContent(File(dir, "article.html").readText()) }
      } catch (_: IOException) {
        Toast.makeText(this@ArticleActivity, R.string.article_read_failed, Toast.LENGTH_SHORT).show()
        finish()
        return@launch
      }
      setContent {
        RollingNotesTheme {
          var selectedLink by rememberSaveable { mutableStateOf<SelectedArticleLink?>(null) }
          var showSource by rememberSaveable { mutableStateOf(false) }
          var showContents by rememberSaveable { mutableStateOf(false) }
          var query by rememberSaveable { mutableStateOf<String?>(null) }
          var reader by remember { mutableStateOf<WebView?>(null) }
          val result = rememberArticleSearch(reader, query)
          // Both contents and in-text links navigate the same WebView. Let it
          // restore the scroll position, after any open reader controls close.
          BackHandler(enabled = reader != null) {
            val view = reader
            if (view != null && view.canGoBack()) view.goBack() else finish()
          }
          BackHandler(enabled = query != null) { query = null }
          BackHandler(enabled = showContents) { showContents = false }
          val colors = MaterialTheme.colorScheme
          val html = remember { readerHtml(heading, content.html, colors, app.notesRepository.articleTabSize.value) }
          Scaffold(topBar = {
            ArticleTopBar(
              title = url.host,
              searchLabel = stringResource(R.string.article_search),
              query = query,
              result = result,
              onQueryChange = {
                showContents = false
                query = it
              },
              onFindNext = { forward -> reader?.findNext(forward) },
              onBack = { if (showContents) showContents = false else finish() },
              backLabel = R.string.close,
            ) {
              if (content.headings.isNotEmpty()) {
                IconToggleButton(
                  checked = showContents,
                  onCheckedChange = { showContents = it },
                  enabled = reader != null,
                ) {
                  Icon(Icons.AutoMirrored.Filled.Toc, stringResource(R.string.article_contents))
                }
              }
              ReaderMenu(url, onOpen = { showContents = false }, onViewSource = { showSource = true })
            }
          }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().clipToBounds()) {
              AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                  WebView(context).apply {
                    setBackgroundColor(colors.background.toArgb())
                    loadOfflineArticle(dir, html, onReady = { reader = it }) { link, text ->
                      selectedLink = SelectedArticleLink(articleLinkUrl(url, link).toString(), text)
                    }
                  }
                },
                onRelease = {
                  reader = null
                  it.setFindListener(null)
                  it.destroy()
                },
              )
              ArticleContents(
                visible = showContents && reader != null,
                title = heading,
                headings = content.headings,
                onDismiss = { showContents = false },
                onSelect = { anchor ->
                  reader?.loadUrl("$ARTICLE_URL#${Uri.encode(anchor)}")
                  showContents = false
                },
              )
            }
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
private fun rememberArticleSearch(reader: WebView?, query: String?): ArticleSearchResult? {
  var result by remember(reader, query) { mutableStateOf<ArticleSearchResult?>(null) }
  LaunchedEffect(reader, query) {
    if (reader == null) return@LaunchedEffect
    if (query.isNullOrEmpty()) {
      reader.setFindListener(null)
      reader.clearMatches()
    } else {
      reader.setFindListener { index, count, done ->
        if (done) result = ArticleSearchResult(index, count)
      }
      reader.findAllAsync(query)
    }
  }
  return result
}

@Composable
private fun ReaderMenu(url: HttpUrl, onOpen: () -> Unit, onViewSource: () -> Unit) {
  val context = LocalContext.current
  var expanded by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = {
      onOpen()
      expanded = true
    }) {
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

private const val LINK_PREVIEW_LIMIT = 120

internal fun articleLinkPreview(link: String): String {
  if (link.codePointCount(0, link.length) <= LINK_PREVIEW_LIMIT) return link
  return link.take(link.offsetByCodePoints(0, LINK_PREVIEW_LIMIT - 1)) + "…"
}

private data class SelectedArticleLink(val url: String, val text: String?) : Serializable

@Composable
private fun ArticleLinkDialog(link: SelectedArticleLink, onDismiss: () -> Unit) {
  val context = LocalContext.current
  val title = stringResource(R.string.article_link)
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        link.text?.let {
          Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        Text(articleLinkPreview(link.url), maxLines = 5, overflow = TextOverflow.Ellipsis)
      }
    },
    confirmButton = {
      TextButton(onClick = {
        copyTextToClipboard(context, title, link.url, R.string.article_link_copy_error)
        onDismiss()
      }) { Text(stringResource(R.string.copy)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}

private const val READER_HOST = "articles.invalid"
private const val ARTICLE_URL = "https://$READER_HOST/article.html"
private val localImage = Regex("""/images/([0-9]{1,2})""")

// Long-press should copy a shareable link, including for offline footnotes.
internal fun articleLinkUrl(article: HttpUrl, link: HttpUrl): HttpUrl {
  if (!link.toString().startsWith("$ARTICLE_URL#")) return link
  val fragment = link.encodedFragment?.removePrefix("ref-")
  return article.newBuilder().encodedFragment(fragment).build()
}

internal fun WebView.loadOfflineArticle(
  directory: File,
  html: String,
  onReady: (WebView) -> Unit = {},
  onLinkLongPress: (HttpUrl, String?) -> Unit,
) {
  settings.apply {
    setSupportZoom(true)
    builtInZoomControls = true
    displayZoomControls = false
    javaScriptEnabled = false
    allowFileAccess = false
    allowContentAccess = false
    blockNetworkLoads = true
    cacheMode = WebSettings.LOAD_NO_CACHE
  }
  val linkHandler = Handler(Looper.getMainLooper()) { message ->
    if (isAttachedToWindow) message.data.getString("url")?.toHttpUrlOrNull()?.let { link ->
      // WebView returns the tapped anchor's text under "title".
      val text = message.data.getString("title")?.trim()?.ifEmpty { null }
      onLinkLongPress(link, text)
    }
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
  webViewClient = OfflineArticleClient(directory, html, onReady)
  loadUrl(ARTICLE_URL)
}

private class OfflineArticleClient(
  private val directory: File,
  private val html: String,
  private val onReady: (WebView) -> Unit,
) : WebViewClient() {
  override fun onPageFinished(view: WebView, url: String) {
    if (url == ARTICLE_URL) onReady(view)
  }

  override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
    if (!request.isForMainFrame) return true
    val url = request.url.toString()
    if (url == ARTICLE_URL || url.startsWith("$ARTICLE_URL#")) return false
    if (request.hasGesture()) url.toHttpUrlOrNull()?.let { openArticleUrl(view.context, it) }
    return true
  }

  override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
    val uri = request.url
    if (request.isForMainFrame && uri.toString().substringBefore('#') == ARTICLE_URL) {
      return WebResourceResponse("text/html", "UTF-8", html.byteInputStream())
    }
    val index = localImage.matchEntire(uri.path.orEmpty())?.groupValues?.get(1)
    if (!request.isForMainFrame && index != null && uri.scheme == "https" && uri.authority == READER_HOST) {
      try {
        openArticleImage(File(directory, index))?.let { (type, stream) ->
          val headers = mapOf("Content-Security-Policy" to "default-src 'none'; style-src 'unsafe-inline'")
          return WebResourceResponse(type, null, 200, "OK", headers, stream)
        }
      } catch (_: IOException) {
        // Images may have been unavailable at download time.
      }
    }
    return WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), null)
  }
}

private fun Color.css() = "#%06x".format(toArgb() and 0xffffff)

// The saved article has a fixed tag format and spans have already been unwrapped.
// Only shrink a single image sharing a link with plain text, never an image-only link.
private val imageLink = Regex("""<a href="[^"]*">([^<]*)<img src="images/[0-9]+" alt="[^"]*">([^<]*)</a>""")

internal fun markInlineImages(body: String): String {
  if ("<img " !in body) return body
  return imageLink.replace(body) { match ->
    val (before, after) = match.destructured
    if (before.isBlank() && after.isBlank()) match.value
    else match.value.replaceFirst("<img ", """<img class="inline" """)
  }
}

private fun readerHtml(title: String, body: String, colors: ColorScheme, tabSize: Int) = """
  <!doctype html>
  <html><head><meta charset="utf-8">
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; base-uri 'none'">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="color-scheme" content="light dark">
  <style>
    body { margin: auto; padding: 8px 20px 48px; max-width: 42em; color: ${colors.onBackground.css()};
           font: 18px/1.6 sans-serif; overflow-wrap: anywhere }
    h1,h2,h3,h4 { line-height: 1.25 } h1 { font-size: 1.65em; margin-top: .5em }
    [id] { scroll-margin-top: 12px }
    a { color: ${colors.primary.css()} } img { display: block; max-width: 100%; height: auto; margin: auto }
    img.inline { display: inline-block; vertical-align: middle; max-height: 1.2em; margin: 0 .1em }
    figure { margin: 1em 0 } figcaption { font-size: .85em }
    blockquote { margin: 1em 0; padding-left: 1em; border-left: 3px solid ${colors.primary.css()} }
    pre,code { tab-size: $tabSize }
    code { white-space: pre-wrap }
    pre code { white-space: inherit }
    pre,figure > code,table { display: block; overflow-x: auto }
    pre,figure > code { white-space: pre; padding: .8em; border-radius: 12px;
                        background: ${colors.surfaceContainerHigh.css()} }
    table { border-collapse: collapse } td,th { padding: .4em; border: 1px solid ${colors.primary.css()} }
  </style></head>
  <body dir="auto"><h1>${TextUtils.htmlEncode(title)}</h1>$body</body></html>
""".trim()
