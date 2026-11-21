package voice.core.data.store

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith
import voice.core.data.InterfaceMode

@RunWith(AndroidJUnit4::class)
class InterfaceModeBootstrapTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before fun reset() {
        context.getSharedPreferences("interfaceModeBootstrap", Context.MODE_PRIVATE).edit().clear().commit()
        context.getDatabasePath("autoBookDB").delete()
        listOf("currentBook", "gridMode", "onboardingCompleted").forEach {
            java.io.File(context.filesDir, "datastore/$it").delete()
        }
    }

    @Test fun `fresh choice survives database creation and restart initialization`() {
        initializeInterfaceMode(context)
        context.getDatabasePath("autoBookDB").apply { parentFile?.mkdirs(); createNewFile() }
        initializeInterfaceMode(context)
        assertEquals(InterfaceMode.DEFAULT, initialInterfaceMode(context))
    }

    @Test fun `existing book data retains minimal`() {
        context.getDatabasePath("autoBookDB").apply { parentFile?.mkdirs(); createNewFile() }
        initializeInterfaceMode(context)
        assertEquals(InterfaceMode.MINIMAL, initialInterfaceMode(context))
    }
}
