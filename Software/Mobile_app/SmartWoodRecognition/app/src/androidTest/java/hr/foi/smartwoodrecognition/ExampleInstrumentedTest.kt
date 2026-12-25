package hr.foi.smartwoodrecognition

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4

import org.junit.Test
import org.junit.runner.RunWith

import org.junit.Assert.*

/**
 * Primjer instrumentiranog testa koji se izvodi na Android uređaju.
 *
 * Vidi [dokumentaciju o testiranju](http://d.android.com/tools/testing).
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    /** Provjeri naziv paketa aplikacije. */
    @Test
    fun useAppContext() {
        /** Context aplikacije koja se testira. */
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("hr.foi.smartwoodrecognition", appContext.packageName)
    }
}