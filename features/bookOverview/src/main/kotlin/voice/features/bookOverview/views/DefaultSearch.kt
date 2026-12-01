package voice.features.bookOverview.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.data.BookId
import voice.core.ui.RavenTheme
import voice.features.bookOverview.search.BookSearchContent
import voice.features.bookOverview.search.BookSearchViewState
import voice.core.ui.R as UiR

@Composable
internal fun DefaultSearch(
    state: BookSearchViewState,
    queryChanged: (String) -> Unit,
    bookClicked: (BookId) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(RavenTheme.colors.bgMain)) {
        Text(
            "Search",
            Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            color = RavenTheme.colors.title,
            fontSize = 24.sp,
            fontWeight = FontWeight.Medium,
        )
        OutlinedTextField(
            value = state.query,
            onValueChange = queryChanged,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            placeholder = { Text("Search your library") },
            leadingIcon = { Icon(painterResource(UiR.drawable.ic_mage_search), null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = {
                        queryChanged("")
                    }) { Icon(painterResource(UiR.drawable.ic_mage_multiply), "Clear search") }
                }
            },
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = RavenTheme.colors.bgStyle,
                    unfocusedContainerColor = RavenTheme.colors.bgStyle,
                    unfocusedBorderColor = RavenTheme.colors.borderMild,
                    focusedBorderColor = RavenTheme.colors.primary,
                    focusedTextColor = RavenTheme.colors.title,
                    unfocusedTextColor = RavenTheme.colors.title,
                ),
        )
        Box(Modifier.weight(1f).fillMaxWidth().background(RavenTheme.colors.bgMain), propagateMinConstraints = true) {
            BookSearchContent(state, PaddingValues(horizontal = 20.dp, vertical = 12.dp), queryChanged, bookClicked)
        }
    }
}
