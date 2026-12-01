package voice.core.common

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlin.coroutines.CoroutineContext

internal actual val platformIoDispatcher: CoroutineContext = Dispatchers.IO
