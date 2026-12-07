package dev.herdr.android

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.herdr.android.state.AppController
import dev.herdr.android.state.AppDestination
import dev.herdr.android.ui.HcIcons
import dev.herdr.core.transport.AuthMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NavigationBackStackTest {

    @Test
    fun serverOptionsOnlyKeepServerAndAuthOnlyKeepsKeyAndPassword() {
        assertEquals(listOf("server" to "Server"), HcIcons.hostIconOptions)
        assertEquals(listOf(AuthMethod.SSH_KEY, AuthMethod.PASSWORD), AuthMethod.entries)
    }

    @Test
    fun androidBackStepsThroughHistoryAndOverlaysInsteadOfExiting() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val controller = AppController(app)

        // Start cleanly at root Home
        controller.minimizeToHome()
        assertEquals(AppDestination.HOME, controller.ui.value.destination)
        assertFalse(controller.canNavigateBack())

        // Navigate Home -> Hosts -> Connect -> SSH Keys
        controller.navigate(AppDestination.HOSTS)
        assertEquals(AppDestination.HOSTS, controller.ui.value.destination)
        assertTrue(controller.canNavigateBack())

        controller.openConnectForm(null, returnTo = AppDestination.HOSTS)
        assertEquals(AppDestination.CONNECT, controller.ui.value.destination)

        controller.navigate(AppDestination.SSH_KEYS)
        assertEquals(AppDestination.SSH_KEYS, controller.ui.value.destination)

        // Open an overlay on top of SSH Keys -> first back dismisses overlay, stays on SSH Keys
        controller.setShowCommandPalette(true)
        assertTrue(controller.navigateBack())
        assertFalse(controller.ui.value.showCommandPalette)
        assertEquals(AppDestination.SSH_KEYS, controller.ui.value.destination)

        // Step back: SSH Keys -> Connect -> Hosts -> Home
        assertTrue(controller.navigateBack())
        assertEquals(AppDestination.CONNECT, controller.ui.value.destination)

        assertTrue(controller.navigateBack())
        assertEquals(AppDestination.HOSTS, controller.ui.value.destination)

        assertTrue(controller.navigateBack())
        assertEquals(AppDestination.HOME, controller.ui.value.destination)

        // On Home sub-page (Inbox page 1), back returns to Home page 0 first
        controller.setHomePage(1)
        assertTrue(controller.canNavigateBack())
        assertTrue(controller.navigateBack())
        assertEquals(0, controller.ui.value.homePageIndex)
        assertEquals(AppDestination.HOME, controller.ui.value.destination)

        // At root Home page 0 with no overlays, back returns false so OS can exit
        assertFalse(controller.canNavigateBack())
        assertFalse(controller.navigateBack())
    }
}
