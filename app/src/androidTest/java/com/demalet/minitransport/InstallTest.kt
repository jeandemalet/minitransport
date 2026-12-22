package com.demalet.minitransport

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Installe files/next.apk par-dessus le jeu, comme une vraie mise a jour. Sans ce fichier, le test est ignore. */
@RunWith(AndroidJUnit4::class)
class InstallTest {
    @Test fun installOver() {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val f = File(c.filesDir, "next.apk")
        assumeTrue(f.isFile)
        Updater(c, Store(c)).commit(f)
        Thread.sleep(20_000)
    }
}
