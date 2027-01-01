package voice.features.ebook

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** How the pages look. Another look means that every page is made again. */
internal data class ReaderLook(
  val settings: ReadingSettings,
  val dark: Boolean,
)

/** [at] is the place in the chapter, where 1 is the title page after its text. */
internal data class PagerPlace(
  val chapter: Int,
  val at: Float,
  val look: ReaderLook,
  /** Counts the requests, so the same place can be asked for twice. */
  val request: Int,
)

internal class ReaderPage(
  val baseUrl: String,
  val html: String,
)

internal interface ChapterPagerListener {
  fun onPosition(
    fraction: Float,
    atEnd: Boolean,
  )

  /** A swipe moved the reader to [chapter], and that chapter is already on screen. */
  fun onTurned(
    chapter: Int,
    at: Float,
  )

  fun onNext()

  fun onPrevious()

  fun onToggle()

  fun onReadFromHere(text: String): (() -> Unit)?

  /** Another page is on screen now. Marks in the text are not on it yet. */
  fun onShown()

  /** The chapter on screen cannot be read. */
  fun onFailed()
}

/**
 * The chapters before and after the one on screen wait above and below it, already drawn, so a
 * swipe moves from the end of one chapter into the next without a stop. A chapter scrolls inside
 * its own page. Only a swipe that starts at its end or its top moves the pages themselves.
 */
@SuppressLint("ViewConstructor")
internal class ChapterPager(
  context: Context,
  private val scope: CoroutineScope,
  private val client: WebViewClient,
  private val chapterCount: Int,
  private val render: suspend (chapter: Int, at: Float, look: ReaderLook) -> ReaderPage?,
  private val listener: ChapterPagerListener,
) : FrameLayout(context) {

  private val density = resources.displayMetrics.density
  private val slop = ViewConfiguration.get(context).scaledTouchSlop
  private val pages = List(3) { Page(context) }
  private var front = pages.first()

  /** The page that shows as soon as it is drawn, for a jump or a new look. */
  private var arriving: Page? = null
  private var place: PagerPlace? = null
  private var motion: Job? = null
  private var stocking: Job? = null

  private var turn: Turn? = null
  private var velocity: VelocityTracker? = null
  private var downX = 0f
  private var downY = 0f
  private var startedAtTop = false
  private var startedAtEnd = false

  private class Turn(
    val to: Page,
    /** 1 to the next chapter, -1 to the one before. */
    val step: Int,
    val fromY: Float,
    var offset: Float = 0f,
    /** True once the finger is up and the other chapter will stay. */
    var settling: Boolean = false,
  )

  init {
    pages.forEach { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
    arrange()
  }

  fun show(target: PagerPlace) {
    val last = place
    if (last != null && last.chapter == target.chapter && last.look == target.look && last.request == target.request) return
    place = target
    setBackgroundColor(Color.parseColor(ReaderHtml.background(target.look.settings, target.look.dark)))
    stocking?.cancel()
    arriving = null
    endMotion()
    when {
      front.chapter == NONE -> front.load(target.chapter, target.at, target.look)
      front.holds(target.chapter, target.look) -> front.moveTo(target.at)
      else -> {
        val page = pages.firstOrNull { it.holds(target.chapter, target.look) } ?: pages.first { it !== front }
        arriving = page
        if (page.holds(target.chapter, target.look)) page.moveTo(target.at) else page.load(target.chapter, target.at, target.look)
        if (page.ready) revealWhenDrawn(page)
      }
    }
  }

  /** Runs [script] on the chapter on screen. [onResult] gets null while [chapter] is not the one. */
  fun evaluate(
    chapter: Int,
    script: String,
    onResult: (String?) -> Unit,
  ) {
    if (front.chapter == chapter && front.ready) front.evaluateJavascript(script, onResult) else onResult(null)
  }

  fun release() {
    motion?.cancel()
    stocking?.cancel()
    velocity?.recycle()
    velocity = null
    removeAllViews()
    pages.forEach { it.close() }
  }

  private fun revealWhenDrawn(page: Page) {
    page.postVisualStateCallback(
      0,
      object : WebView.VisualStateCallback() {
        override fun onComplete(requestId: Long) {
          if (arriving === page) reveal(page)
        }
      },
    )
  }

  private fun reveal(page: Page) {
    val leaving = front
    arriving = null
    front = page
    page.translationY = 0f
    page.alpha = 0f
    page.z = 1f
    motion = scope.launch {
      Animatable(0f).animateTo(1f, tween(FADE_MS)) { page.alpha = value }
      arrange()
    }
    settled(leaving)
  }

  private fun settled(leaving: Page) {
    leaving.evaluateJavascript("window.ravenClearHighlight && ravenClearHighlight()", null)
    front.evaluateJavascript("window.ravenReport && ravenReport()", null)
    listener.onShown()
    stock(STOCK_DELAY_MS)
  }

  /** Puts the page on screen in its place and the others out of sight. */
  private fun arrange() {
    pages.forEach { page ->
      val shown = page === front
      page.z = 0f
      page.alpha = 1f
      page.translationY = if (shown) 0f else HIDDEN * maxOf(height, 1)
      page.importantForAccessibility = if (shown) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
  }

  override fun onSizeChanged(
    w: Int,
    h: Int,
    oldw: Int,
    oldh: Int,
  ) {
    super.onSizeChanged(w, h, oldw, oldh)
    endMotion()
    arrange()
  }

  /** Loads the chapters around the one on screen, one at a time so reading stays smooth. */
  private fun stock(afterMs: Long = 0) {
    stocking?.cancel()
    stocking = scope.launch {
      delay(afterMs)
      if (arriving != null || turn != null || !front.ready) return@launch
      for (step in listOf(1, -1)) {
        val page = neighbour(step) ?: continue
        if (!page.ready) break
        page.moveTo(if (step > 0) 0f else 1f)
      }
    }
  }

  /** The page beside the one on screen. It starts to load when no page holds that chapter yet. */
  private fun neighbour(step: Int): Page? {
    val look = place?.look ?: return null
    val chapter = front.chapter + step
    if (chapter !in 0 until chapterCount) return null
    return pages.firstOrNull { it.holds(chapter, look) } ?: run {
      val other = front.chapter - step
      val free = pages.firstOrNull { it !== front && !it.holds(other, look) } ?: return null
      free.also { it.load(chapter, if (step > 0) 0f else 1f, look) }
    }
  }

  // The page asks for every touch while it scrolls. Only the parents must hear that, because
  // this view has to see a swipe that goes past the end of the chapter.
  override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
    parent?.requestDisallowInterceptTouchEvent(disallowIntercept)
  }

  override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
    track(event)
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        endMotion()
        downX = event.x
        downY = event.y
        val turns = front.ready && arriving == null && place?.look?.settings?.layout == ReaderLayout.Scroll
        startedAtTop = turns && front.atTop
        startedAtEnd = turns && front.atEnd
      }
      MotionEvent.ACTION_POINTER_DOWN -> {
        startedAtTop = false
        startedAtEnd = false
      }
      MotionEvent.ACTION_MOVE -> {
        val dx = event.x - downX
        val dy = event.y - downY
        if (abs(dy) <= slop || abs(dy) <= abs(dx)) return false
        // After a long press the finger selects text.
        if (event.eventTime - event.downTime > ViewConfiguration.getLongPressTimeout()) return false
        val step = if (dy < 0 && startedAtEnd) 1 else if (dy > 0 && startedAtTop) -1 else return false
        val page = neighbour(step) ?: return false
        page.moveTo(if (step > 0) 0f else 1f)
        turn = Turn(page, step, fromY = event.y)
        parent?.requestDisallowInterceptTouchEvent(true)
        return true
      }
    }
    return false
  }

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent): Boolean {
    val turn = turn ?: return false
    track(event)
    when (event.actionMasked) {
      MotionEvent.ACTION_MOVE -> move(turn, event.y - turn.fromY)
      MotionEvent.ACTION_UP -> {
        val tracker = velocity
        tracker?.computeCurrentVelocity(1000)
        val speed = -(tracker?.yVelocity ?: 0f) * turn.step
        val far = abs(turn.offset) > height * TURN_SHARE
        settle(turn, commit = speed > FLING_DP * density || far && speed > -FLING_DP * density, speed = tracker?.yVelocity ?: 0f)
      }
      MotionEvent.ACTION_CANCEL -> settle(turn, commit = false, speed = 0f)
    }
    return true
  }

  private fun track(event: MotionEvent) {
    val tracker = if (event.actionMasked == MotionEvent.ACTION_DOWN) {
      velocity?.recycle()
      VelocityTracker.obtain().also { velocity = it }
    } else {
      velocity
    }
    tracker?.addMovement(event)
  }

  private fun move(
    turn: Turn,
    offset: Float,
  ) {
    val full = height.toFloat()
    turn.offset = if (turn.step > 0) offset.coerceIn(-full, 0f) else offset.coerceIn(0f, full)
    front.translationY = turn.offset
    turn.to.translationY = turn.offset + full * turn.step
  }

  private fun settle(
    turn: Turn,
    commit: Boolean,
    speed: Float,
  ) {
    turn.settling = commit
    val target = if (commit) -height.toFloat() * turn.step else 0f
    motion = scope.launch {
      Animatable(turn.offset).animateTo(
        target,
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = SETTLE_STIFFNESS, visibilityThreshold = 1f),
        initialVelocity = speed,
      ) { move(turn, value) }
      endMotion()
    }
  }

  /** Finishes a turn or a fade at once, for example because the next swipe starts. */
  private fun endMotion() {
    val ending = turn
    turn = null
    motion?.cancel()
    motion = null
    val leaving = front
    if (ending?.settling == true) front = ending.to
    arrange()
    if (ending?.settling != true) return
    val at = if (ending.step > 0) 0f else 1f
    place = place?.copy(chapter = front.chapter, at = at)
    listener.onTurned(front.chapter, at)
    settled(leaving)
  }

  private fun onPageReady(page: Page) {
    when {
      page === arriving -> revealWhenDrawn(page)
      page === front -> {
        Timing.mark("reader.ready")
        listener.onShown()
        stock(STOCK_DELAY_MS)
      }
      else -> stock()
    }
  }

  @SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
  private inner class Page(context: Context) : WebView(context) {
    var chapter = NONE
      private set
    var ready = false
      private set
    private var look: ReaderLook? = null
    private var at = 0f
    private var loadedAt = 0f
    private var loading: Job? = null

    // The scroll position is a whole number of pixels and can stop a little short of the end.
    private val tolerance = 8 * density
    val atTop: Boolean get() = computeVerticalScrollOffset() <= tolerance
    val atEnd: Boolean get() = computeVerticalScrollRange() - computeVerticalScrollExtent() - computeVerticalScrollOffset() <= tolerance

    init {
      settings.javaScriptEnabled = true
      settings.allowFileAccess = false
      settings.blockNetworkLoads = true
      settings.offscreenPreRaster = true
      overScrollMode = OVER_SCROLL_NEVER
      outlineProvider = null
      // The reader's own background shows before the page loads, instead of white.
      setBackgroundColor(Color.TRANSPARENT)
      addJavascriptInterface(bridge(), "Raven")
      webViewClient = client
    }

    private fun bridge() = ReaderBridge(
      onPosition = { value, end -> ifShown { listener.onPosition(value, end) } },
      onNext = { ifShown { listener.onNext() } },
      onPrevious = { ifShown { listener.onPrevious() } },
      onToggle = { ifShown { listener.onToggle() } },
      onReadFromHere = { text -> listener.onReadFromHere(text) },
      onReady = {
        if (!ready && chapter != NONE) {
          ready = true
          if (at != loadedAt) go()
          onPageReady(this)
        }
      },
    )

    private fun ifShown(action: () -> Unit) {
      if (this === front && arriving == null) action()
    }

    fun holds(
      chapter: Int,
      look: ReaderLook,
    ): Boolean = this.chapter == chapter && this.look == look

    fun load(
      chapter: Int,
      at: Float,
      look: ReaderLook,
    ) {
      loading?.cancel()
      this.chapter = chapter
      this.look = look
      this.at = at
      loadedAt = at
      ready = false
      loading = scope.launch {
        val page = render(chapter, at, look)
        when {
          page != null -> loadDataWithBaseURL(page.baseUrl, page.html, "text/html", "utf-8", null)
          this@Page === front || this@Page === arriving -> listener.onFailed()
        }
      }
    }

    fun moveTo(at: Float) {
      this.at = at
      if (ready) go()
    }

    private fun go() = evaluateJavascript("window.ravenGo && ravenGo($at)", null)

    fun close() {
      loading?.cancel()
      chapter = NONE
      destroy()
    }
  }

  private companion object {
    const val NONE = -1

    /** Far enough that a hidden page never shows while another one moves. */
    const val HIDDEN = 2f
    const val FADE_MS = 180
    const val STOCK_DELAY_MS = 250L
    const val TURN_SHARE = 0.18f
    const val FLING_DP = 300f
    const val SETTLE_STIFFNESS = 320f
  }
}
