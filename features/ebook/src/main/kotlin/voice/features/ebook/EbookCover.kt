package voice.features.ebook

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import voice.core.data.ebook.SourceDocument
import java.io.File

const val EBOOK_COVER_RATIO = 2f / 3f

/**
 * Portrait cover. Artwork keeps its aspect ratio: covers close to portrait are cropped to fill,
 * other shapes are fitted on a tinted background, so nothing is stretched.
 */
@Composable
fun EbookCover(
  document: SourceDocument,
  modifier: Modifier = Modifier,
) {
  val shape = RoundedCornerShape(8.dp)
  Box(
    modifier
      .aspectRatio(EBOOK_COVER_RATIO)
      .clip(shape)
      .background(fallbackBrush(document.title)),
    contentAlignment = Alignment.Center,
  ) {
    // Checked once per cover, not on every frame.
    val path = androidx.compose.runtime.remember(document.coverPath) { document.coverPath?.takeIf { File(it).exists() } }
    if (path == null) {
      Text(
        text = document.title,
        modifier = Modifier.padding(12.dp),
        color = Color.White,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = 5,
        overflow = TextOverflow.Ellipsis,
      )
    } else {
      val width = document.coverWidth
      val height = document.coverHeight
      val ratio = if (width != null && height != null && height > 0) width.toFloat() / height else EBOOK_COVER_RATIO
      val nearPortrait = ratio in 0.55f..0.8f
      AsyncImage(
        model = File(path),
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = if (nearPortrait) ContentScale.Crop else ContentScale.Fit,
      )
    }
  }
}

private fun fallbackBrush(title: String): Brush {
  val palettes = listOf(
    listOf(Color(0xFF3D5A80), Color(0xFF293241)),
    listOf(Color(0xFF8E4162), Color(0xFF41292C)),
    listOf(Color(0xFF2A9D8F), Color(0xFF264653)),
    listOf(Color(0xFFB5651D), Color(0xFF4A2C1A)),
    listOf(Color(0xFF5E548E), Color(0xFF231942)),
  )
  return Brush.verticalGradient(palettes[(title.hashCode() and 0x7fffffff) % palettes.size])
}
