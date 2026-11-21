package voice.features.settings.views

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import voice.core.data.InterfaceMode
import voice.core.data.LibraryLayout
import voice.core.ui.DesignIcon
import voice.core.ui.RavenTheme

@Composable
internal fun InterfaceModeDialog(
    selected: InterfaceMode,
    onSave: (InterfaceMode) -> Unit,
    onDismiss: () -> Unit,
) {
    var choice by remember { mutableStateOf(selected) }
    // In "Together" mode the library mixes square and portrait covers in a masonry grid, which
    // has no 3×3 form.
    val together = voice.core.common.rootGraphAs<voice.features.ebook.EbookGraph>().ebookPreferences.libraryMode.value ==
        voice.features.ebook.LibraryMode.Together
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = RavenTheme.colors.bgMain,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text("Mode", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 18.sp, color = RavenTheme.colors.title)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InterfaceMode.entries.forEach { mode ->
                    val active = choice == mode
                    val tint = if (active) RavenTheme.colors.primary else RavenTheme.colors.title
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(active, role = Role.RadioButton, onClick = {
                                choice = mode
                            })
                            .heightIn(min = 40.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        DesignIcon(
                            if (mode ==
                                InterfaceMode.MINIMAL
                            ) {
                                "mode_mage_layout_down_fill"
                            } else {
                                "mode_mage_gem_stone_fill"
                            },
                            null,
                            Modifier.size(24.dp),
                            tint,
                        )
                        Text(
                            if (mode ==
                                InterfaceMode.MINIMAL
                            ) {
                                "Minimal"
                            } else {
                                "Default"
                            },
                            Modifier.weight(1f),
                            color = tint,
                            fontSize = 16.sp,
                        )
                        RadioButton(
                            active,
                            null,
                            colors =
                                RadioButtonDefaults.colors(
                                    selectedColor = RavenTheme.colors.primary,
                                    unselectedColor = RavenTheme.colors.caption,
                                ),
                        )
                    }
                }
            }
            Button(onClick = {
                onSave(choice)
            }, modifier = Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(12.dp)) { Text("Save Settings") }
        }
    }
}

@Composable
internal fun NewLayoutDialog(
    selected: LibraryLayout,
    onSave: (LibraryLayout) -> Unit,
    onDismiss: () -> Unit,
) {
    var choice by remember { mutableStateOf(selected) }
    // In "Together" mode the library mixes square and portrait covers in a masonry grid, which
    // has no 3×3 form.
    val together = voice.core.common.rootGraphAs<voice.features.ebook.EbookGraph>().ebookPreferences.libraryMode.value ==
        voice.features.ebook.LibraryMode.Together
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = RavenTheme.colors.bgMain,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text("Layout", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 18.sp, color = RavenTheme.colors.title)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                LibraryLayout.entries.chunked(3).forEach { layouts ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        layouts.forEach { layout ->
                            val active = layout == choice
                            val available = !(together && layout == LibraryLayout.GRID_3)
                            val tint = when {
                                !available -> RavenTheme.colors.caption.copy(alpha = 0.4f)
                                active -> RavenTheme.colors.primary
                                else -> RavenTheme.colors.title
                            }
                            Column(
                                Modifier.weight(1f).selectable(active, enabled = available, role = Role.RadioButton, onClick = {
                                    choice = layout
                                }),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth().height(80.dp),
                                    shape = RoundedCornerShape(5.dp),
                                    color = RavenTheme.colors.bgMain,
                                    border =
                                        BorderStroke(
                                            if (active) 1.5.dp else .5.dp,
                                            if (active) tint else RavenTheme.colors.borderMild,
                                        ),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        val asset =
                                            when (layout) {
                                                LibraryLayout.ROW -> "layout_boxicons_rows4_filled"
                                                LibraryLayout.WOOD_SHELF -> "layout_wood_shelf"
                                                LibraryLayout.ADAPTIVE_SHELF -> "layout_adaptive_shelf"
                                                LibraryLayout.CARD -> "layout_mage_microsoft_windows"
                                                LibraryLayout.GRID_2 -> "layout_group3"
                                                LibraryLayout.GRID_3 -> "layout_glyphs_grid_sm_bold"
                                            }
                                        DesignIcon(asset, null, Modifier.size(48.dp), tint)
                                    }
                                }
                                Text(layout.label, color = tint, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Button(onClick = {
                onSave(choice)
            }, modifier = Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(12.dp)) { Text("Save Settings") }
        }
    }
}
