package voice.features.ebook

/**
 * Builds the reader page around a chapter. The book's own HTML is kept; Raven's style sheet
 * goes last with !important, so the reader's choices win without changing the book file.
 */
internal object ReaderHtml {

  // The reader's top and bottom bars float over the page, so the text stays clear of them.
  private const val TOP_BAR_PX = 64
  private const val BOTTOM_BAR_PX = 88

  fun wrap(
    chapterHtml: String,
    settings: ReadingSettings,
    darkSystem: Boolean,
    startFraction: Float,
    nextTitle: String? = null,
  ): String {
    val css = css(settings, darkSystem, titlePage = nextTitle != null)
    val script = PLACE_SCRIPT + "\n" + GLIDE + "\n" + script(settings.layout, startFraction) + "\n" + HIGHLIGHT_SCRIPT + "\n" + READ_FROM_HERE_SCRIPT
    val footer = nextTitle?.let { "<div id=\"raven-next\"><span>Next chapter</span><b>${DocumentConverter.escape(it)}</b></div>" }.orEmpty()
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

  private fun theme(
    settings: ReadingSettings,
    darkSystem: Boolean,
  ): ReaderTheme = when (settings.theme) {
    ReaderTheme.System -> if (darkSystem) ReaderTheme.Dark else ReaderTheme.Light
    else -> settings.theme
  }

  /** With "System", the page has the same background as the app around it. */
  fun background(
    settings: ReadingSettings,
    darkSystem: Boolean,
  ): String = if (settings.theme == ReaderTheme.System && darkSystem) "#00030a" else theme(settings, darkSystem).background

  private fun css(
    settings: ReadingSettings,
    darkSystem: Boolean,
    titlePage: Boolean,
  ): String {
    val theme = theme(settings, darkSystem)
    val background = background(settings, darkSystem)
    val font = if (settings.fontFamily == ReaderFont.Original) "" else "font-family: ${settings.fontFamily.css} !important;"
    val paged = settings.layout == ReaderLayout.Paged
    // Column width plus gap equals the screen width, so one page turn is one screen.
    val horizontal = settings.horizontalPaddingDp * 2
    return """
      html { background: ${background} !important; ${if (paged) PAGED_ROOT else "height: auto !important;"} }
      html, body { margin: 0 !important; padding: 0 !important; }
      body {
        background: ${background} !important;
        color: ${theme.text} !important;
        font-size: ${settings.fontSizeSp}px !important;
        line-height: ${settings.lineHeight} !important;
        padding: ${settings.verticalPaddingDp + TOP_BAR_PX}px ${settings.horizontalPaddingDp}px ${settings.verticalPaddingDp + BOTTOM_BAR_PX}px ${settings.horizontalPaddingDp}px !important;
        box-sizing: border-box !important;
        overflow-wrap: break-word;
        ${
      if (paged) {
        "height: 100vh !important; column-width: calc(100vw - ${horizontal}px); column-gap: ${horizontal}px; column-fill: auto; overflow: hidden !important;"
      } else {
        "height: auto !important; min-height: 100vh !important; overflow: visible !important;"
      }
    }
      }
      body * { color: inherit !important; background-color: transparent !important; line-height: inherit !important; $font }
      p, li, blockquote, div { text-align: ${settings.alignment.css} !important; }
      p { margin-top: 0 !important; margin-bottom: ${settings.paragraphSpacingEm}em !important; }
      img, svg, video { max-width: 100% !important; height: auto !important; }
      a { color: inherit !important; }
      ::highlight(raven) { background-color: rgba(255, 193, 7, 0.38); }
      ${if (titlePage) titlePageCss(settings, theme, background, font, paged) else ""}
    """.trimIndent()
  }

  /**
   * A full screen between two chapters. In Scroll, a swipe that goes past the end of the text
   * glides onto it (see [GLIDE]).
   */
  private fun titlePageCss(
    settings: ReadingSettings,
    theme: ReaderTheme,
    background: String,
    font: String,
    paged: Boolean,
  ): String {
    return """
      ${if (paged) "#raven-next.shown { visibility: visible !important; }" else ""}
      #raven-next {
        ${if (paged) "position: fixed; inset: 0; visibility: hidden;" else ""}
        box-sizing: border-box; width: 100%; height: 100vh; overflow: hidden;
        display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 12px;
        padding: ${TOP_BAR_PX}px ${settings.horizontalPaddingDp + 12}px ${BOTTOM_BAR_PX}px;
        background: $background; color: ${theme.text}; text-align: center; user-select: none; -webkit-user-select: none;
      }
      #raven-next span { font: 13px sans-serif; opacity: 0.65; }
      #raven-next b { font-weight: normal; font-size: ${settings.fontSizeSp * 1.5}px; line-height: 1.3; text-wrap: balance; overflow-wrap: anywhere; $font }
    """.trimIndent()
  }

  private fun script(
    layout: ReaderLayout,
    startFraction: Float,
  ): String = if (layout == ReaderLayout.Paged) {
    """
      (function() {
        var body = document.body, next = document.getElementById('raven-next'), onTitle = false;
        if (next) document.documentElement.appendChild(next);
        // window.innerWidth is a whole number. The difference would push the text to the side page by page.
        function width() { return body.getBoundingClientRect().width; }
        function pages() { return Math.max(1, Math.round(body.scrollWidth / width())); }
        function page() { return Math.round(body.scrollLeft / width()); }
        function title(shown) {
          onTitle = shown && !!next;
          if (next) next.classList.toggle('shown', onTitle);
        }
        window.ravenReveal = function(rect) {
          title(false);
          var p = Math.floor((rect.left + body.scrollLeft) / width());
          if (p !== page()) go(p);
        };
        function go(p) {
          body.scrollLeft = p * width();
          report();
        }
        function forward() {
          if (page() < pages() - 1) go(page() + 1);
          else if (next && !onTitle) { title(true); report(); }
          else Raven.nextChapter();
        }
        function back() {
          if (onTitle) { title(false); report(); }
          else if (page() > 0) go(page() - 1);
          else Raven.previousChapter();
        }
        var place = ravenPlace(
          function(r) { return r.right <= 0; },
          function() { return body.scrollLeft / Math.max(1, body.scrollWidth - width()); },
          function(value, rect) {
            if (rect) body.scrollLeft = Math.floor((rect.left + body.scrollLeft) / width()) * width();
            else body.scrollLeft = Math.round(value * (pages() - 1)) * width();
            title(value >= 1);
          });
        function report() { place.report(page() >= pages() - 1, onTitle); }
        $OPENING
        window.addEventListener('resize', function() { place.restore(); });
        var sx = 0, sy = 0, st = 0;
        document.addEventListener('touchstart', function(e) { sx = e.touches[0].clientX; sy = e.touches[0].clientY; st = Date.now(); }, {passive: true});
        document.addEventListener('touchend', function(e) {
          var dx = e.changedTouches[0].clientX - sx, dy = e.changedTouches[0].clientY - sy;
          if (Date.now() - st > 700) return;
          if (Math.abs(dx) > 70 && Math.abs(dx) > 2 * Math.abs(dy)) { if (dx < 0) forward(); else back(); }
          else if (Math.abs(dy) > 90 && Math.abs(dy) > 2 * Math.abs(dx)) { if (dy < 0) forward(); else back(); }
        }, {passive: true});

        document.addEventListener('click', function(e) {
          var x = e.clientX / window.innerWidth;
          if (x < 0.3) back(); else if (x > 0.7) forward(); else Raven.toggleControls();
        });
      })();
    """.trimIndent()
  } else {
    """
      (function() {
        var next = document.getElementById('raven-next');
        if (next) document.documentElement.appendChild(next);
        function end() { return Math.max(0, document.documentElement.scrollHeight - window.innerHeight); }
        function textEnd() { return next ? Math.max(0, document.body.offsetHeight - window.innerHeight) : end(); }
        function onTitle() { return !!next && window.scrollY > textEnd() + window.innerHeight / 2; }
        window.ravenReveal = function(rect) {
          if (rect.top < 90 || rect.bottom > window.innerHeight - 110) {
            window.scrollTo({ top: Math.min(textEnd(), window.scrollY + rect.top - window.innerHeight / 3), behavior: 'smooth' });
          }
        };
        // The first line that is fully below the reader's top bar.
        var place = ravenPlace(
          function(r) { return r.top < $TOP_BAR_PX - 1; },
          function() { return Math.min(1, window.scrollY / Math.max(1, textEnd())); },
          function(value, rect) {
            if (rect) window.scrollTo(0, Math.min(textEnd(), window.scrollY + rect.top - $TOP_BAR_PX));
            else window.scrollTo(0, value >= 1 ? end() : value * textEnd());
          });
        function report() { place.report(window.scrollY >= textEnd() - 4, onTitle()); }
        $OPENING
        var glide = next ? ravenGlide(textEnd, end) : null;
        window.addEventListener('resize', function() { clearTimeout(timer); if (glide) glide.stop(); place.restore(); });
        // The app turns the chapter when a swipe starts at the end or the top. A swipe to the side turns it from anywhere.
        var sx = 0, sy = 0, st = 0;
        document.addEventListener('touchstart', function(e) { sx = e.touches[0].clientX; sy = e.touches[0].clientY; st = Date.now(); }, {passive: true});
        document.addEventListener('touchend', function(e) {
          var dx = e.changedTouches[0].clientX - sx, dy = e.changedTouches[0].clientY - sy;
          if (Date.now() - st > 700) return;
          if (Math.abs(dx) > 70 && Math.abs(dx) > 2 * Math.abs(dy)) { if (dx < 0) Raven.nextChapter(); else Raven.previousChapter(); }
        }, {passive: true});

        var timer;
        window.addEventListener('scroll', function() {
          clearTimeout(timer);
          timer = setTimeout(report, 200);
        });
        document.addEventListener('click', function() { Raven.toggleControls(); });
      })();
    """.trimIndent()
  }.replace(START, startFraction.toString())

  // Without this the browser drags the whole document along with the finger.
  private const val PAGED_ROOT = "height: 100% !important; overflow: hidden !important; touch-action: none;"

  private const val START = "RAVEN_START"

  /**
   * Nobody reads between the text and the title page, so a swipe that ends there glides on to the
   * side it was moving to, at the speed it had. The browser's own scroll snapping pulled the text
   * back after every swipe in a long chapter.
   */
  private const val GLIDE = """
    function ravenGlide(textEnd, end) {
      var root = document.documentElement, touching = false, frame = 0, y = window.scrollY, at = 0, speed = 0;
      function stop() {
        cancelAnimationFrame(frame);
        frame = 0;
        root.style.removeProperty('overflow-y');
      }
      // A spring without a bounce, so the motion has no corner where the finger lets go.
      function glideTo(target) {
        var stiffness = 0.011, from = window.scrollY - target, push = speed + stiffness * from, start = performance.now();
        // A faster start would carry it past the target and back.
        if (push * from < 0) push = 0;
        // Ends the browser's own motion from the swipe.
        root.style.setProperty('overflow-y', 'hidden', 'important');
        function step(now) {
          var time = Math.max(0, now - start), left = (from + push * time) * Math.exp(-stiffness * time);
          if (time > 60 && Math.abs(left) < 0.5) { stop(); window.scrollTo(0, target); return; }
          window.scrollTo(0, target + left);
          frame = requestAnimationFrame(step);
        }
        frame = requestAnimationFrame(step);
      }
      function settle() {
        var past = window.scrollY - textEnd();
        if (touching || frame || past < 1 || window.scrollY > end() - 2) return;
        glideTo(speed < 0 ? textEnd() : end());
      }
      function released() { touching = false; requestAnimationFrame(settle); }
      document.addEventListener('touchstart', function() { touching = true; stop(); }, {passive: true});
      document.addEventListener('touchend', released, {passive: true});
      document.addEventListener('touchcancel', released, {passive: true});
      window.addEventListener('scroll', function() {
        var now = performance.now();
        if (!frame && now > at) speed = (window.scrollY - y) / Math.max(8, now - at);
        y = window.scrollY; at = now;
        settle();
      });
      return { stop: stop };
    }"""

  /** The app moves a page that is not on screen yet with ravenGo, and asks for its place once it is. */
  private const val OPENING = """
        window.ravenGo = function(value) { place.show(value); };
        window.ravenReport = report;
        window.addEventListener('load', function() { place.show($START); report(); Raven.onReady(); });"""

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
        if (!node.nodeValue.trim() || node.parentNode.closest('script,style')) continue;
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
        // Only the title page is place 1, so a book closed at the end of the text opens there again.
        report: function(atEnd, onTitle) {
          kept = onTitle ? 1 : Math.min(document.getElementById('raven-next') ? 0.9999 : 1, read());
          Raven.onPosition(kept, atEnd);
        }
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
