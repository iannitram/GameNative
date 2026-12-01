package com.winlator.container

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Robolectric is needed because Container's static init reads Environment at class load.
//
// The headless Steam host only runs inside the store package. In any other build a container
// that asks for it launches bionic Steam instead; the stored settings stay as they are.
@RunWith(RobolectricTestRunner::class)
class ContainerSteamFallbackTest {
    private val original = Container.headlessHostAvailable

    @After
    fun restore() {
        Container.headlessHostAvailable = original
    }

    private fun container(realSteam: Boolean, bionicSteam: Boolean, steamType: String) =
        Container("test-id").apply {
            setLaunchRealSteam(realSteam)
            setLaunchBionicSteam(bionicSteam)
            setSteamType(steamType)
        }

    @Test
    fun headless_setting_launches_bionic_steam_when_the_host_is_unavailable() {
        Container.headlessHostAvailable = false
        val c = container(realSteam = true, bionicSteam = false, steamType = Container.STEAM_TYPE_HEADLESS)
        assertFalse(c.isLaunchRealSteam)
        assertFalse(c.isLaunchHeadlessSteam)
        assertTrue(c.isLaunchBionicSteam)
    }

    @Test
    fun the_stored_settings_are_not_changed_by_the_fallback() {
        Container.headlessHostAvailable = false
        val c = container(realSteam = true, bionicSteam = false, steamType = Container.STEAM_TYPE_HEADLESS)
        assertTrue(c.isLaunchRealSteamSetting)
        assertFalse(c.isLaunchBionicSteamSetting)
    }

    @Test
    fun headless_setting_is_kept_when_the_host_is_available() {
        Container.headlessHostAvailable = true
        val c = container(realSteam = true, bionicSteam = false, steamType = Container.STEAM_TYPE_HEADLESS)
        assertTrue(c.isLaunchRealSteam)
        assertTrue(c.isLaunchHeadlessSteam)
        assertFalse(c.isLaunchBionicSteam)
    }

    @Test
    fun valve_client_types_are_left_alone_when_the_host_is_unavailable() {
        Container.headlessHostAvailable = false
        for (type in listOf(Container.STEAM_TYPE_NORMAL, Container.STEAM_TYPE_LIGHT, Container.STEAM_TYPE_ULTRALIGHT)) {
            val c = container(realSteam = true, bionicSteam = false, steamType = type)
            assertTrue(type, c.isLaunchRealSteam)
            assertFalse(type, c.isLaunchHeadlessSteam)
            assertFalse(type, c.isLaunchBionicSteam)
        }
    }

    @Test
    fun no_steam_client_stays_no_steam_client() {
        Container.headlessHostAvailable = false
        val c = container(realSteam = false, bionicSteam = false, steamType = Container.STEAM_TYPE_HEADLESS)
        assertFalse(c.isLaunchRealSteam)
        assertFalse(c.isLaunchBionicSteam)
    }

    @Test
    fun bionic_setting_is_unchanged() {
        Container.headlessHostAvailable = false
        val c = container(realSteam = false, bionicSteam = true, steamType = Container.STEAM_TYPE_HEADLESS)
        assertFalse(c.isLaunchRealSteam)
        assertTrue(c.isLaunchBionicSteam)
    }
}
