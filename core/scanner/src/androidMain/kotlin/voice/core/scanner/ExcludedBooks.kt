package voice.core.scanner

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/** Books inside an added folder that the listener chose not to import. The scan skips them. */
@SingleIn(AppScope::class)
@Inject
public class ExcludedBooks(context: Context) {

  private val preferences = context.getSharedPreferences("excluded_books", Context.MODE_PRIVATE)

  public fun all(): Set<String> = preferences.getStringSet(KEY, emptySet()).orEmpty()

  public fun exclude(uris: Collection<String>) {
    preferences.edit().putStringSet(KEY, all() + uris).apply()
  }

  public fun include(uris: Collection<String>) {
    preferences.edit().putStringSet(KEY, all() - uris.toSet()).apply()
  }

  private companion object {
    const val KEY = "uris"
  }
}
