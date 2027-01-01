package voice.features.ebook.captions

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import voice.core.common.rootGraphAs
import voice.core.ui.RavenTheme
import voice.features.ebook.EbookGraph
import voice.features.ebook.RavenScreen
import voice.features.ebook.ScreenHeader
import voice.features.ebook.formatBytes
import voice.features.ebook.voices.DownloadedRow
import voice.features.ebook.voices.ModelState
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** Shown until the words are ahead of the voice. A very short wait shows nothing, so it does not flash. */
@Composable
internal fun CatchingUp(message: String) {
  val alpha = remember { Animatable(0f) }
  LaunchedEffect(Unit) { alpha.animateTo(1f, tween(300, delayMillis = 200)) }
  Column(
    Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    VoiceWave(Modifier.width(200.dp).height(72.dp))
    Text(
      message,
      Modifier.padding(top = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
      fontSize = 16.sp,
      color = RavenTheme.colors.support,
    )
  }
}

/** Three soft curves that flow like a voice. They stand still when the phone has animations off. */
@Composable
private fun VoiceWave(modifier: Modifier) {
  var time by remember { mutableFloatStateOf(0.6f) }
  LaunchedEffect(Unit) {
    if (!ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
    val start = withFrameNanos { it }
    while (true) withFrameNanos { time = 0.6f + (it - start) / 1e9f }
  }
  val color = RavenTheme.colors.primary
  val path = remember { Path() }
  Canvas(modifier) {
    WAVES.forEach { (speed, waves, height, strength) ->
      path.rewind()
      // The whole wave breathes a little, as speech is louder and softer.
      val loud = height * (0.72f + 0.28f * sin(time * 1.9f * speed))
      for (step in 0..STEPS) {
        val x = step / STEPS.toFloat()
        val envelope = sin(PI.toFloat() * x).pow(2)
        val y = size.height * (0.5f + 0.5f * loud * envelope * sin(2 * PI.toFloat() * waves * x - time * 3.2f * speed))
        if (step == 0) path.moveTo(0f, y) else path.lineTo(x * size.width, y)
      }
      drawPath(path, color, strength, Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
    }
  }
}

private data class Wave(
  val speed: Float,
  val waves: Float,
  val height: Float,
  val strength: Float,
)

private val WAVES = listOf(Wave(0.7f, 1.6f, 0.5f, 0.22f), Wave(1.25f, 2.6f, 0.62f, 0.45f), Wave(1f, 2.1f, 0.9f, 1f))
private const val STEPS = 64

/** The one download that captions need. */
@Composable
internal fun CaptionsSetup(
  state: ModelState,
  onInstall: () -> Unit,
  onCancel: () -> Unit,
  modifier: Modifier,
) {
  Column(
    modifier.verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    VoiceWave(Modifier.width(200.dp).height(72.dp))
    Text(
      "Read along as you listen",
      Modifier.padding(top = 20.dp),
      fontSize = 22.sp,
      fontWeight = FontWeight.Medium,
      textAlign = TextAlign.Center,
      color = RavenTheme.colors.title,
    )
    Text(
      "See the narrator's words as you hear them. It works on your phone, without the internet, for books in English.",
      Modifier.padding(top = 8.dp, bottom = 20.dp),
      fontSize = 14.sp,
      lineHeight = 20.sp,
      textAlign = TextAlign.Center,
      color = RavenTheme.colors.support,
    )
    if (state is ModelState.Failed) {
      Text(state.message, Modifier.padding(bottom = 12.dp), fontSize = 13.sp, textAlign = TextAlign.Center, color = RavenTheme.colors.errorBase)
    }
    when (state) {
      is ModelState.Downloading -> {
        LinearProgressIndicator(progress = { state.doneBytes.toFloat() / state.totalBytes }, modifier = Modifier.fillMaxWidth())
        Text("${formatBytes(state.doneBytes)} of ${formatBytes(state.totalBytes)}", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
        TextButton(onClick = onCancel) { Text("Stop") }
      }
      ModelState.Verifying -> {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Almost ready", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = RavenTheme.colors.caption)
      }
      else -> Button(onClick = onInstall, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) {
        Text(
          when (state) {
            is ModelState.Paused -> "Continue the download"
            is ModelState.Failed -> "Try again"
            else -> "Get captions · ${formatBytes(CaptionModel.downloadBytes)}"
          },
        )
      }
    }
  }
}

/** Captions in Settings: the download before it is there, and the space it uses afterwards. */
@Composable
fun CaptionsScreen() {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val installer = graph.modelInstaller
  val state = installer.states.collectAsState().value[CaptionModel.id] ?: ModelState.NotInstalled
  RavenScreen {
    ScreenHeader("Captions", onBack = { graph.ebookNavigator.goBack() })
    if (state == ModelState.Installed) {
      CaptionsReady(graph, Modifier.weight(1f))
    } else {
      CaptionsSetup(
        state = state,
        onInstall = { installer.install(CaptionModel) },
        onCancel = { installer.cancel(CaptionModel.id) },
        modifier = Modifier.fillMaxWidth().weight(1f),
      )
    }
  }
}

@Composable
private fun CaptionsReady(
  graph: EbookGraph,
  modifier: Modifier,
) {
  val scope = rememberCoroutineScope()
  var saved by remember { mutableLongStateOf(0L) }
  LaunchedEffect(Unit) { saved = graph.captionStore.sizeBytes() }
  Column(
    modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    VoiceWave(Modifier.padding(top = 24.dp).width(200.dp).height(72.dp))
    Text("Captions are ready", Modifier.padding(top = 20.dp), fontSize = 22.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
    Text(
      "Play an audiobook and tap Captions in the player to read the narrator's words.",
      Modifier.padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 28.dp),
      fontSize = 14.sp,
      lineHeight = 20.sp,
      textAlign = TextAlign.Center,
      color = RavenTheme.colors.support,
    )
    DownloadedRow(
      title = "Captions on this phone",
      detail = "${formatBytes(CaptionModel.installedSizeBytes + saved)} with the text of your books",
      removeLabel = "Remove captions and their text",
      onRemove = {
        scope.launch {
          // The text goes first: this view closes, and its scope with it, when the model is gone.
          graph.captionSession.clear()
          graph.modelInstaller.remove(CaptionModel.id)
        }
      },
    )
  }
}
