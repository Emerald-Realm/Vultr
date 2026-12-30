@file:OptIn(ExperimentalTextApi::class)

package voice.core.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak

private fun hostGroteskFont(weight: FontWeight): Font {
  return Font(
    resId = R.font.host_grotesk,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
  )
}

val HostGrotesk: FontFamily = FontFamily(
  hostGroteskFont(FontWeight.Light),
  hostGroteskFont(FontWeight.Normal),
  hostGroteskFont(FontWeight.Medium),
  hostGroteskFont(FontWeight.SemiBold),
  hostGroteskFont(FontWeight.Bold),
)

/** All lines get about the same length, so no text ends with one lonely word on its last line. */
val BalancedLines: LineBreak = LineBreak(
  strategy = LineBreak.Strategy.Balanced,
  strictness = LineBreak.Strictness.Normal,
  wordBreak = LineBreak.WordBreak.Default,
)

val VoiceTypography: Typography = Typography().run {
  copy(
    displayLarge = displayLarge.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    displayMedium = displayMedium.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    displaySmall = displaySmall.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    headlineLarge = headlineLarge.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    headlineMedium = headlineMedium.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    headlineSmall = headlineSmall.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    titleLarge = titleLarge.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    titleMedium = titleMedium.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    titleSmall = titleSmall.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    bodyLarge = bodyLarge.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    bodyMedium = bodyMedium.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    bodySmall = bodySmall.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    labelLarge = labelLarge.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    labelMedium = labelMedium.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
    labelSmall = labelSmall.copy(fontFamily = HostGrotesk, lineBreak = BalancedLines),
  )
}
