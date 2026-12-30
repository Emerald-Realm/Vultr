package voice.features.ebook

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import voice.core.common.rootGraphAs
import voice.core.ui.RavenTheme
import java.io.File

/** The e-book version of Edit details: cover, title, author, year and description. */
@Composable
fun EbookEditScreen(documentId: String) {
  val graph = remember { rootGraphAs<EbookGraph>() }
  val repository = graph.ebookRepository
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val document by remember(documentId) { repository.document(documentId) }.collectAsState(initial = null)
  var title by remember { mutableStateOf("") }
  var author by remember { mutableStateOf("") }
  var year by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var loaded by remember { mutableStateOf(false) }

  LaunchedEffect(document) {
    val doc = document ?: return@LaunchedEffect
    if (loaded) return@LaunchedEffect
    title = doc.title
    author = doc.author.orEmpty()
    year = doc.year?.toString().orEmpty()
    description = doc.description.orEmpty()
    loaded = true
  }

  val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
    val doc = document ?: return@rememberLauncherForActivityResult
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      val file = withContext(Dispatchers.IO) {
        File(context.filesDir, "ebook-covers/${doc.id}-${System.currentTimeMillis()}.jpg").also { target ->
          target.parentFile?.mkdirs()
          context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
        }
      }
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
      repository.updateDocument(doc.id) { it.copy(coverPath = file.path, coverWidth = bounds.outWidth, coverHeight = bounds.outHeight) }
    }
  }

  RavenScreen {
    ScreenHeader("Edit Book", onBack = { graph.ebookNavigator.goBack() })
    val doc = document ?: return@RavenScreen
    Column(
      Modifier
        .weight(1f)
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // The editor shows the image itself, without a spine or a disc.
        androidx.compose.runtime.CompositionLocalProvider(voice.core.ui.LocalArtworkStyle provides voice.core.data.ArtworkStyle.DEFAULT) {
          EbookCover(doc, Modifier.fillMaxWidth(0.45f).clickable { gallery.launch("image/*") })
        }
      }
      Text(
        "Change cover",
        Modifier.align(Alignment.CenterHorizontally).clickable { gallery.launch("image/*") },
        color = RavenTheme.colors.primary,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
      )
      Field("Title", title) { title = it }
      Field("Author", author) { author = it }
      Field("Date", year) { year = it.filter(Char::isDigit).take(4) }
      Field("Description", description, singleLine = false) { description = it }
      Spacer(Modifier.height(8.dp))
    }
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp, vertical = 12.dp)
        .height(48.dp)
        .clickable {
          scope.launch {
            repository.updateDocument(doc.id) {
              it.copy(
                title = title.trim().ifBlank { it.title },
                author = author.trim().ifBlank { null },
                year = year.toIntOrNull(),
                description = description.trim().ifBlank { null },
              )
            }
            graph.ebookNavigator.goBack()
          }
        },
      shape = RoundedCornerShape(12.dp),
      color = RavenTheme.colors.primary,
    ) {
      Box(contentAlignment = Alignment.Center) {
        Text("Save Updates", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 16.sp)
      }
    }
  }
}

@Composable
private fun Field(
  label: String,
  value: String,
  singleLine: Boolean = true,
  onChange: (String) -> Unit,
) {
  Column {
    Text(label, fontSize = 12.sp, color = RavenTheme.colors.caption)
    Spacer(Modifier.height(4.dp))
    OutlinedTextField(
      value = value,
      onValueChange = onChange,
      modifier = Modifier.fillMaxWidth(),
      singleLine = singleLine,
      minLines = if (singleLine) 1 else 4,
      shape = RoundedCornerShape(12.dp),
    )
  }
}
