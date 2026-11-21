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

val VoiceTypography: Typography = Typography().run {
  copy(
    displayLarge = displayLarge.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    displayMedium = displayMedium.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    displaySmall = displaySmall.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    headlineLarge = headlineLarge.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    headlineMedium = headlineMedium.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    headlineSmall = headlineSmall.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    titleLarge = titleLarge.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    titleMedium = titleMedium.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    titleSmall = titleSmall.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    bodyLarge = bodyLarge.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    bodyMedium = bodyMedium.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    bodySmall = bodySmall.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    labelLarge = labelLarge.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    labelMedium = labelMedium.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
    labelSmall = labelSmall.copy(fontFamily = HostGrotesk, lineBreak = LineBreak.Paragraph),
  )
}
