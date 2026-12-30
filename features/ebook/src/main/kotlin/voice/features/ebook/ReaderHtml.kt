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
    nextTitle: String? = null,
  ): String {
    val theme = when (settings.theme) {
      ReaderTheme.System -> if (darkSystem) ReaderTheme.Dark else ReaderTheme.Light
      else -> settings.theme
    }
    val css = css(settings, theme)
    val script = PLACE_SCRIPT + "\n" + script(settings.layout, startFraction) + "\n" + HIGHLIGHT_SCRIPT + "\n" + READ_FROM_HERE_SCRIPT
    val footer = if (settings.layout == ReaderLayout.Scroll && nextTitle != null) {
      "<div id=\"raven-next\"><span>Swipe up for the next chapter</span><b>${DocumentConverter.escape(nextTitle)}</b></div>"
    } else {
      ""
    }
    val headClose = Regex("</head>", RegexOption.IGNORE_CASE)
    val bodyClose = Regex("</body>", RegexOption.IGNORE_CASE)
    var html = chapterHtml
    html = if (headClose.containsMatchIn(html)) {
      headClose.replaceFirst(html, Regex.escapeReplacement("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>$css</style></head>"))
    } else {
      "<html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><style>$css</style></head><body>$html</body></html>"
    }
    html = if (bodyClose.containsMatchIn(html)) bodyClose.replaceFirst(html, Regex.escapeReplacement("$footer<script>$script</script></body>")) else "$html$footer<script>$script</script>"
    return html
  }

  private fun css(
    settings: ReadingSettings,
    theme: ReaderTheme,
  ): String {
    // With "System", the page has the same background as the app around it.
    val background = if (settings.theme == ReaderTheme.System && theme == ReaderTheme.Dark) "#00030a" else theme.background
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
      html { background: ${background} !important; }
      html, body { margin: 0 !important; padding: 0 !important; }
      body {
        background: ${background} !important;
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
      ::highlight(raven) { background-color: rgba(255, 193, 7, 0.38); }
      #raven-next { margin: 48px 0 24px 0 !important; padding: 20px 0 !important; text-align: center !important; opacity: 0.6; font-family: sans-serif !important; font-size: 14px !important; }
      #raven-next span, #raven-next b { display: block !important; text-align: center !important; }
      #raven-next b { margin-top: 4px !important; font-size: 16px !important; }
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
        window.ravenReveal = function(rect) {
          var p = Math.floor((rect.left + body.scrollLeft) / window.innerWidth);
          if (p !== page()) go(p);
        };
        function go(p) {
          body.scrollLeft = p * window.innerWidth;
          report();
        }
        var place = ravenPlace(
          function(r) { return r.right <= 0; },
          function() { return body.scrollLeft / Math.max(1, body.scrollWidth - window.innerWidth); },
          function(value, rect) {
            if (rect) body.scrollLeft = Math.floor((rect.left + body.scrollLeft) / window.innerWidth) * window.innerWidth;
            else body.scrollLeft = Math.round(value * (pages() - 1)) * window.innerWidth;
          });
        function report() { place.report(page() >= pages() - 1); }
        window.addEventListener('load', function() { place.show($startFraction); report(); });
        window.addEventListener('resize', function() { place.restore(); });
        var sx = 0, sy = 0, st = 0;
        document.addEventListener('touchstart', function(e) { sx = e.touches[0].clientX; sy = e.touches[0].clientY; st = Date.now(); }, {passive: true});
        document.addEventListener('touchend', function(e) {
          var dx = e.changedTouches[0].clientX - sx, dy = e.changedTouches[0].clientY - sy;
          if (Date.now() - st > 700) return;
          var forward = null;
          if (Math.abs(dx) > 70 && Math.abs(dx) > 2 * Math.abs(dy)) forward = dx < 0;
          else if (Math.abs(dy) > 90 && Math.abs(dy) > 2 * Math.abs(dx)) forward = dy < 0;
          if (forward === true) { if (page() < pages() - 1) go(page() + 1); else Raven.nextChapter(); }
          if (forward === false) { if (page() > 0) go(page() - 1); else Raven.previousChapter(); }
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
        window.ravenReveal = function(rect) {
          if (rect.top < 90 || rect.bottom > window.innerHeight - 110) window.scrollBy({ top: rect.top - window.innerHeight / 3, behavior: 'smooth' });
        };
        // The first line that is fully below the reader's top bar.
        var place = ravenPlace(
          function(r) { return r.top < $TOP_BAR_PX - 1; },
          function() { return Math.min(1, window.scrollY / max()); },
          function(value, rect) {
            if (rect) window.scrollBy(0, rect.top - $TOP_BAR_PX); else window.scrollTo(0, value * max());
          });
        function report() { place.report(window.scrollY >= max() - 4 || document.documentElement.scrollHeight <= window.innerHeight); }
        window.addEventListener('load', function() { place.show($startFraction); report(); });
        window.addEventListener('resize', function() { clearTimeout(timer); place.restore(); });
        // A swipe up that starts at the end of the chapter turns to the next one; a swipe down
        // that starts at the top turns back. The page cannot scroll there, so nothing else moves.
        var sx = 0, sy = 0, st = 0, atEnd = false, atTop = false;
        document.addEventListener('touchstart', function(e) {
          sx = e.touches[0].clientX; sy = e.touches[0].clientY; st = Date.now();
          atEnd = window.scrollY >= max() - 4; atTop = window.scrollY <= 4;
        }, {passive: true});
        document.addEventListener('touchend', function(e) {
          var dx = e.changedTouches[0].clientX - sx, dy = e.changedTouches[0].clientY - sy;
          if (Date.now() - st > 700) return;
          if (Math.abs(dx) > 70 && Math.abs(dx) > 2 * Math.abs(dy)) { if (dx < 0) Raven.nextChapter(); else Raven.previousChapter(); }
          else if (Math.abs(dy) > 90 && Math.abs(dy) > 2 * Math.abs(dx)) {
            if (dy < 0 && atEnd && window.scrollY >= max() - 4) Raven.nextChapter();
            else if (dy > 0 && atTop && window.scrollY <= 4) Raven.previousChapter();
          }
        }, {passive: true});

        var timer;
        window.addEventListener('scroll', function() {
          clearTimeout(timer);
          timer = setTimeout(report, 200);
        });
        document.addEventListener('click', function() { Raven.toggleControls(); });
      })();
    """.trimIndent()
  }

  /**
   * The place in a chapter is the share of its text before the first line on screen. A share of
   * the scroll height would move when the screen turns or the text size changes. A chapter
   * without text, such as a full-page picture, uses the scroll position.
   */
  private val PLACE_SCRIPT = """
    function ravenPlace(isBefore, scrolled, moveTo) {
      var nodes = [], starts = [], total = 0, kept = 0;
      var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT), node;
      while ((node = walker.nextNode())) {
        if (!node.nodeValue.trim() || node.parentNode.closest('script,style,#raven-next')) continue;
        nodes.push(node); starts.push(total); total += node.nodeValue.length;
      }
      function rectAt(n, offset) {
        var range = document.createRange(), length = nodes[n].nodeValue.length;
        for (var i = offset; i < Math.min(length, offset + 200); i++) {
          range.setStart(nodes[n], i); range.setEnd(nodes[n], i + 1);
          var rects = range.getClientRects();
          for (var k = 0; k < rects.length; k++) if (rects[k].width > 0) return rects[k];
        }
        return null;
      }
      function firstFalse(count, test) {
        var low = 0, high = count;
        while (low < high) { var mid = (low + high) >> 1; if (test(mid)) low = mid + 1; else high = mid; }
        return low;
      }
      function before(n, offset) { var rect = rectAt(n, offset); return !!rect && isBefore(rect); }
      function read() {
        if (!total) return scrolled();
        var n = Math.max(0, firstFalse(nodes.length, function(i) { return before(i, 0); }) - 1);
        var length = nodes[n].nodeValue.length;
        var offset = firstFalse(length, function(i) { return before(n, i); });
        return Math.min(1, (starts[n] + offset) / total);
      }
      function show(value) {
        kept = value;
        if (!total || value <= 0 || value >= 1) { moveTo(value, null); return; }
        var target = Math.round(value * total);
        var n = Math.max(0, firstFalse(nodes.length, function(i) { return starts[i] <= target; }) - 1);
        var rect = rectAt(n, target - starts[n]) || (n + 1 < nodes.length ? rectAt(n + 1, 0) : null);
        moveTo(value, rect);
      }
      return {
        show: show,
        restore: function() { show(kept); },
        report: function(atEnd) { kept = read(); Raven.onPosition(kept, atEnd); }
      };
    }
  """.trimIndent()

  /** Opens the text of a PDF at a page and reports the page that the listener scrolls to. */
  fun pdfPageScript(page: Int): String = """
    <script>(function() {
      var touched = false, timer;
      window.addEventListener('load', function() {
        var start = document.getElementById('page-${page + 1}');
        if (start) start.scrollIntoView();
      });
      document.addEventListener('touchstart', function() { touched = true; }, {passive: true});
      window.addEventListener('scroll', function() {
        clearTimeout(timer);
        timer = setTimeout(function() {
          if (!touched) return;
          var pages = document.querySelectorAll('h4[id^="page-"]'), current = 0;
          for (var i = 0; i < pages.length; i++) if (pages[i].getBoundingClientRect().top <= 100) current = i;
          if (window.scrollY + window.innerHeight >= document.documentElement.scrollHeight - 4) current = pages.length - 1;
          Raven.onPage(current);
        }, 200);
      });
    })();</script>
  """.trimIndent()

  /**
   * Read-along. Marks the passage being spoken and keeps it in view. The spoken text comes from
   * the same chapter, but every tag became a space (a drop cap "O" + "kay" reads "O kay"), so
   * both sides are compared with all whitespace removed and quotes simplified. The search moves forward from the last match, so a repeated phrase
   * marks the right place.
   */
  private val HIGHLIGHT_SCRIPT = """
    (function() {
      var flat = null, map = null, last = 0;
      function simple(c) {
        if (c === '\u2018' || c === '\u2019') return "'";
        if (c === '\u201C' || c === '\u201D') return '"';
        return c.toLowerCase();
      }
      function build() {
        flat = ''; map = [];
        var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT), node;
        while ((node = walker.nextNode())) {
          if (node.parentNode && node.parentNode.closest && node.parentNode.closest('#raven-next')) continue;
          var text = node.nodeValue;
          for (var i = 0; i < text.length; i++) {
            var c = text[i];
            if (/\s/.test(c)) continue;
            flat += simple(c); map.push([node, i]);
          }
        }
      }
      window.ravenHighlight = function(text) {
        if (!window.CSS || !CSS.highlights) return false;
        if (flat === null) build();
        var want = '';
        for (var i = 0; i < text.length; i++) want += simple(text[i]);
        want = want.replace(/\s+/g, '');
        if (!want) return false;
        var probe = want.slice(0, 48);
        var at = flat.indexOf(probe, last);
        if (at < 0) at = flat.indexOf(probe);
        if (at < 0) return false;
        last = at;
        var end = Math.min(map.length - 1, at + want.length - 1);
        var range = document.createRange();
        range.setStart(map[at][0], map[at][1]);
        range.setEnd(map[end][0], map[end][1] + 1);
        CSS.highlights.set('raven', new Highlight(range));
        if (window.ravenReveal) window.ravenReveal(range.getBoundingClientRect());
        return true;
      };
      window.ravenClearHighlight = function() { if (window.CSS && CSS.highlights) CSS.highlights.delete('raven'); };
    })();
  """.trimIndent()

  /** A double tap on a word sends the text from there on, so the audio can start at that sentence. */
  private val READ_FROM_HERE_SCRIPT = """
    (function() {
      document.addEventListener('dblclick', function(e) {
        var range = document.caretRangeFromPoint && document.caretRangeFromPoint(e.clientX, e.clientY);
        if (!range || range.startContainer.nodeType !== 3) return;
        var node = range.startContainer, text = node.nodeValue.slice(range.startOffset);
        var start = node.nodeValue.slice(0, range.startOffset).search(/\S+$/);
        if (start >= 0) text = node.nodeValue.slice(start);
        var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
        walker.currentNode = node;
        while (text.replace(/\s/g, '').length < 60 && (node = walker.nextNode())) text += node.nodeValue;
        if (Raven.readFromHere(text)) e.preventDefault();
      });
    })();
  """.trimIndent()
}
