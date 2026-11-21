package voice.app.misc

import android.content.Context
import android.content.pm.PackageManager
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import voice.app.BuildConfig
import voice.features.bookOverview.details.GoogleBooksApiKey
import java.security.MessageDigest

@ContributesTo(AppScope::class)
interface GoogleBooksApiKeyModule {

  @Provides
  @SingleIn(AppScope::class)
  fun googleBooksApiKey(context: Context): GoogleBooksApiKey = GoogleBooksApiKey(
    value = BuildConfig.GOOGLE_BOOKS_API_KEY.ifBlank { null },
    packageName = context.packageName,
    certificateSha1 = signingCertificateSha1(context),
  )
}

// Android-restricted Google API keys only accept REST calls that name the app's package and signing certificate.
private fun signingCertificateSha1(context: Context): String? = runCatching {
  val signingInfo = context.packageManager
    .getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    .signingInfo ?: return null
  val certificate = if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners.first() else signingInfo.signingCertificateHistory.last()
  MessageDigest.getInstance("SHA-1").digest(certificate.toByteArray()).joinToString("") { "%02X".format(it) }
}.getOrNull()
