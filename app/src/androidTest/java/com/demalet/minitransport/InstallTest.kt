package com.demalet.minitransport

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Installe files/next.apk par-dessus le jeu, comme une vraie mise a jour, avec le profil files/next.dm s'il est la. Sans fichier, le test est ignore. */
@RunWith(AndroidJUnit4::class)
class InstallTest {
    @Test fun installOver() {
        val c = InstrumentationRegistry.getInstrumentation().targetContext
        val f = File(c.filesDir, "next.apk")
        assumeTrue(f.isFile)
        val dm = File(c.filesDir, "next.dm")
        Updater(c).commit(f, if (dm.isFile) java.util.Base64.getEncoder().encodeToString(dm.readBytes()) else null)
        Thread.sleep(20_000)
    }
}
