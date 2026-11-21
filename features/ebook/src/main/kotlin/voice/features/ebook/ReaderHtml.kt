package voice.features.ebook

/**
 * Builds the reader page around a chapter. The book's own HTML is kept; Raven's style sheet
 * goes last with !important, so the reader's choices win without changing the book file.
 */
internal object ReaderHtml {

  private const val TOP_BAR_PX = 64
  private const val BOTTOM_BAR_PX = 88

  fun wrap(
    chapterHtml: String,
    settings: ReadingSettings,
    darkSystem: Boolean,
    startFraction: Float,
  ): String {
    val theme = when (settings.theme) {
      ReaderTheme.System -> if (darkSystem) ReaderTheme.Dark else ReaderTheme.Light
      else -> settings.theme
    }
    val css = css(settings, theme)
    val script = script(settings.layout, startFraction)
    val headClose = Regex("</head>", RegexOption.IGNORE_CASE)
    val bodyClose = Regex("</body>", RegexOption.IGNORE_CASE)
    var html = chapterHtml
    html = if (headClose.containsMatchIn(html)) {
      headClose.replaceFirst(html, "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>$css</style></head>")
    } else {
      "<html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>$css</style></head><body>$html</body></html>"
    }
    html = if (bodyClose.containsMatchIn(html)) bodyClose.replaceFirst(html, "<script>$script</script></body>") else "$html<script>$script</script>"
    return html
  }

  private fun css(
    settings: ReadingSettings,
    theme: ReaderTheme,
  ): String {
    // In scroll mode the reader's top and bottom bars float over the page, so the text starts
    // below the top bar and can scroll fully above the bottom bar.
    val scrolling = settings.layout == ReaderLayout.Scroll
    val topInset = if (scrolling) TOP_BAR_PX else 0
    val bottomInset = if (scrolling) BOTTOM_BAR_PX else 0
    val font = if (settings.fontFamily == ReaderFont.Original) "" else "font-family: ${settings.fontFamily.css} !important;"
    val paged = settings.layout == ReaderLayout.Paged
    // Column width plus gap equals the screen width, so one page turn is one screen.
    val horizontal = settings.horizontalPaddingDp * 2
    return """
      html { background: ${theme.background} !important; }
      html, body { margin: 0 !important; padding: 0 !important; }
      body {
        background: ${theme.background} !important;
        color: ${theme.text} !important;
        font-size: ${settings.fontSizeSp}px !important;
        line-height: ${settings.lineHeight} !important;
        padding: ${settings.verticalPaddingDp + topInset}px ${settings.horizontalPaddingDp}px ${settings.verticalPaddingDp + bottomInset}px ${settings.horizontalPaddingDp}px !important;
        box-sizing: border-box !important;
        overflow-wrap: break-word;
        ${if (paged) "height: 100vh !important; column-width: calc(100vw - ${horizontal}px); column-gap: ${horizontal}px; column-fill: auto; overflow: hidden;" else ""}
      }
      body * { color: inherit !important; background-color: transparent !important; line-height: inherit !important; $font }
      p, li, blockquote, div { text-align: ${settings.alignment.css} !important; }
      p { margin-top: 0 !important; margin-bottom: ${settings.paragraphSpacingEm}em !important; }
      img, svg, video { max-width: 100% !important; height: auto !important; }
      a { color: inherit !important; }
    """.trimIndent()
  }

  private fun script(
    layout: ReaderLayout,
    startFraction: Float,
  ): String = if (layout == ReaderLayout.Paged) {
    """
      (function() {
        var body = document.body;
        function pages() { return Math.max(1, Math.round(body.scrollWidth / window.innerWidth)); }
        function page() { return Math.round(body.scrollLeft / window.innerWidth); }
        function go(p) {
          body.scrollLeft = p * window.innerWidth;
          Raven.onPosition(pages() <= 1 ? 1 : p / (pages() - 1));
        }
        window.addEventListener('load', function() { go(Math.round($startFraction * (pages() - 1))); });
        var sx = 0, sy = 0, st = 0;
        document.addEventListener('touchstart', function(e) { sx = e.touches[0].clientX; sy = e.touches[0].clientY; st = Date.now(); }, {passive: true});
        document.addEventListener('touchend', function(e) {
          var dx = e.changedTouches[0].clientX - sx, dy = e.changedTouches[0].clientY - sy;
          if (Date.now() - st < 600 && Math.abs(dx) > 70 && Math.abs(dx) > 2 * Math.abs(dy)) { if (dx < 0) { if (page() < pages() - 1) go(page() + 1); else Raven.nextChapter(); } else { if (page() > 0) go(page() - 1); else Raven.previousChapter(); } }
        }, {passive: true});

        document.addEventListener('click', function(e) {
          var x = e.clientX / window.innerWidth;
          if (x < 0.3) { if (page() > 0) go(page() - 1); else Raven.previousChapter(); }
          else if (x > 0.7) { if (page() < pages() - 1) go(page() + 1); else Raven.nextChapter(); }
          else Raven.toggleControls();
        });
      })();
    """.trimIndent()
  } else {
    """
      (function() {
        function max() { return Math.max(1, document.documentElement.scrollHeight - window.innerHeight); }
        window.addEventListener('load', function() { window.scrollTo(0, $startFraction * max()); });
        var sx = 0, sy = 0, st = 0;
        document.addEventListener('touchstart', function(e) { sx = e.touches[0].clientX; sy = e.touches[0].clientY; st = Date.now(); }, {passive: true});
        document.addEventListener('touchend', function(e) {
          var dx = e.changedTouches[0].clientX - sx, dy = e.changedTouches[0].clientY - sy;
          if (Date.now() - st < 600 && Math.abs(dx) > 70 && Math.abs(dx) > 2 * Math.abs(dy)) { if (dx < 0) Raven.nextChapter(); else Raven.previousChapter(); }
        }, {passive: true});

        var timer;
        window.addEventListener('scroll', function() {
          clearTimeout(timer);
          timer = setTimeout(function() { Raven.onPosition(Math.min(1, window.scrollY / max())); }, 200);
        });
        document.addEventListener('click', function() { Raven.toggleControls(); });
      })();
    """.trimIndent()
  }
}
