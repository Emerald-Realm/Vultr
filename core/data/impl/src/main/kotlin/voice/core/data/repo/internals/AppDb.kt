package voice.core.data.repo.internals

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import voice.core.data.BookContent
import voice.core.data.Bookmark
import voice.core.data.Chapter
import voice.core.data.ListeningSession
import voice.core.data.RecentBookSearch
import voice.core.data.ebook.AudiobookConversion
import voice.core.data.ebook.EbookDao
import voice.core.data.ebook.LibraryMembership
import voice.core.data.ebook.ReadingProgress
import voice.core.data.ebook.ReadingSettingsRow
import voice.core.data.ebook.SourceDocument
import voice.core.data.repo.internals.dao.BookContentDao
import voice.core.data.repo.internals.dao.BookSearchFts
import voice.core.data.repo.internals.dao.BookmarkDao
import voice.core.data.repo.internals.dao.ChapterDao
import voice.core.data.repo.internals.dao.ListeningSessionDao
import voice.core.data.repo.internals.dao.RecentBookSearchDao
import voice.core.data.repo.internals.migrations.ListeningSessionMigration60
import voice.core.data.repo.internals.migrations.Migration56

@Database(
  entities = [
    Chapter::class,
    BookContent::class,
    Bookmark::class,
    BookSearchFts::class,
    RecentBookSearch::class,
    ListeningSession::class,
    SourceDocument::class,
    LibraryMembership::class,
    ReadingProgress::class,
    ReadingSettingsRow::class,
    AudiobookConversion::class,
  ],
  version = AppDb.VERSION,
  autoMigrations = [
    AutoMigration(from = 51, to = 52),
    AutoMigration(from = 52, to = 53),
    AutoMigration(from = 54, to = 55),
    AutoMigration(from = 55, to = 56),
    AutoMigration(from = 56, to = 57, spec = Migration56::class),
    AutoMigration(from = 57, to = 58),
    AutoMigration(from = 58, to = 59),
    AutoMigration(from = 59, to = 60),
    AutoMigration(from = 60, to = 61, spec = ListeningSessionMigration60::class),
    AutoMigration(from = 61, to = 62),
    AutoMigration(from = 62, to = 63),
    AutoMigration(from = 63, to = 64),
    AutoMigration(from = 64, to = 65),
  ],
)
@TypeConverters(Converters::class)
public abstract class AppDb : RoomDatabase() {

  public abstract fun chapterDao(): ChapterDao
  public abstract fun bookContentDao(): BookContentDao
  public abstract fun bookmarkDao(): BookmarkDao

  public abstract fun recentBookSearchDao(): RecentBookSearchDao

  public abstract fun listeningSessionDao(): ListeningSessionDao

  public abstract fun ebookDao(): EbookDao

  internal companion object {
    const val VERSION = 65
    const val DATABASE_NAME = "autoBookDB"
  }
}
