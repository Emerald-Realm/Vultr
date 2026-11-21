package voice.core.data.repo

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import voice.core.data.Chapter
import voice.core.data.ChapterId
import voice.core.data.activeMarkData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import voice.core.data.repo.internals.dao.ChapterDao
import voice.core.data.runForMaxSqlVariableNumber

// One shared instance, so every reader sees the same cache and change signals.
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class ChapterRepoImpl(private val dao: ChapterDao) : ChapterRepo {

  private val cache: MutableMap<ChapterId, Chapter?> = java.util.Collections.synchronizedMap(mutableMapOf())

  override suspend fun get(id: ChapterId): Chapter? {
    // this does not use getOrPut because a `null` value should also be cached
    if (!cache.containsKey(id)) {
      cache[id] = dao.chapter(id)
    }
    return cache[id]
  }

  internal suspend fun warmup(ids: List<ChapterId>) {
    val missing = ids.filter { it !in cache }
    missing
      .runForMaxSqlVariableNumber {
        dao.chapters(it)
      }
      .forEach { cache[it.id] = it }
  }

  private val _marksChanged = MutableSharedFlow<ChapterId>(extraBufferCapacity = 64)
  override val marksChanged: Flow<ChapterId> = _marksChanged

  internal val marksVersion = MutableStateFlow(0)

  override suspend fun put(chapter: Chapter) {
    val previous = cache[chapter.id]
    dao.insert(chapter)
    cache[chapter.id] = chapter
    if (previous != null && previous.activeMarkData != chapter.activeMarkData) {
      marksVersion.value++
      _marksChanged.tryEmit(chapter.id)
    }
  }
}
