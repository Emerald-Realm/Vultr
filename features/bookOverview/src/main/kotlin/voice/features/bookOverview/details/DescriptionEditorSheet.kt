package voice.features.bookOverview.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.ui.RavenTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DescriptionEditorSheet(
  initial: String,
  lookup: DescriptionLookupState,
  onFind: () -> Unit,
  onNextSuggestion: () -> Unit,
  onDismissSuggestion: () -> Unit,
  onSave: (String) -> Unit,
  onClose: () -> Unit,
) {
  var text by remember { mutableStateOf(initial) }
  LaunchedEffect(Unit) { onFind() }
  ModalBottomSheet(
    onDismissRequest = onClose,
    containerColor = RavenTheme.colors.bgMain,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
      Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .imePadding()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp)
        .padding(bottom = 20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Text(
        "Description",
        Modifier.fillMaxWidth(),
        fontSize = 22.sp,
        textAlign = TextAlign.Center,
        color = RavenTheme.colors.title,
      )
      SuggestionArea(
        lookup = lookup,
        onFind = onFind,
        onUse = { text = it },
        onNext = onNextSuggestion,
        onDismiss = onDismissSuggestion,
      )
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Your description", Modifier.weight(1f), fontSize = 12.sp, color = RavenTheme.colors.caption)
        TextButton(onClick = { text = "" }, enabled = text.isNotEmpty()) { Text("Clear") }
      }
      OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Write a description, or use a suggestion above") },
        minLines = 6,
        maxLines = 14,
        shape = RoundedCornerShape(12.dp),
      )
      Button(
        onClick = { onSave(text) },
        modifier = Modifier.fillMaxWidth().height(46.dp),
      ) { Text("Save description") }
    }
  }
}

@Composable
private fun SuggestionArea(
  lookup: DescriptionLookupState,
  onFind: () -> Unit,
  onUse: (String) -> Unit,
  onNext: () -> Unit,
  onDismiss: () -> Unit,
) {
  when (lookup) {
    DescriptionLookupState.Idle -> TextButton(onClick = onFind) { Text("Find a description online") }
    DescriptionLookupState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
      CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
      Spacer(Modifier.size(12.dp))
      Text("Looking for a description online…", fontSize = 14.sp, color = RavenTheme.colors.caption)
    }
    DescriptionLookupState.NotFound -> StatusRow("No description found online for this book.", onFind, onDismiss)
    DescriptionLookupState.Offline -> StatusRow("Couldn't reach the internet.", onFind, onDismiss)
    is DescriptionLookupState.Found -> SuggestionCard(lookup, onUse = { onUse(it); onDismiss() }, onNext = onNext, onDismiss = onDismiss)
  }
}

@Composable
private fun StatusRow(
  message: String,
  onRetry: () -> Unit,
  onDismiss: () -> Unit,
) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(message, Modifier.weight(1f), fontSize = 14.sp, color = RavenTheme.colors.caption)
    TextButton(onClick = onRetry) { Text("Try again") }
    TextButton(onClick = onDismiss) { Text("Dismiss") }
  }
}

@Composable
private fun SuggestionCard(
  found: DescriptionLookupState.Found,
  onUse: (String) -> Unit,
  onNext: () -> Unit,
  onDismiss: () -> Unit,
) {
  val suggestion = found.current
  Surface(shape = RoundedCornerShape(12.dp), color = RavenTheme.colors.bgStyle) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          "Suggestion from ${suggestion.source}",
          Modifier.weight(1f),
          fontSize = 12.sp,
          fontWeight = FontWeight.Medium,
          color = RavenTheme.colors.primary,
        )
        if (found.suggestions.size > 1) {
          Text("${found.index + 1} of ${found.suggestions.size}", fontSize = 12.sp, color = RavenTheme.colors.caption)
        }
      }
      if (suggestion.matchedTitle.isNotBlank()) {
        Text(suggestion.matchedTitle, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = RavenTheme.colors.title)
      }
      Text(
        suggestion.text,
        Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = RavenTheme.colors.subTitle,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = { onUse(suggestion.text) }) { Text("Use this") }
        if (found.suggestions.size > 1) TextButton(onClick = onNext) { Text("Try another") }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onDismiss) { Text("Dismiss") }
      }
    }
  }
}
