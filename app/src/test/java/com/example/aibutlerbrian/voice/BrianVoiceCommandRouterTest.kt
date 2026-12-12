package com.example.aibutlerbrian.voice

import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.RemoteMessage
import com.example.aibutlerbrian.lighting.AutomationTargetScope
import com.example.aibutlerbrian.lighting.LightingAutomation
import com.example.aibutlerbrian.lighting.LightingAutomationManager
import com.example.aibutlerbrian.macros.CinemaPreset
import com.example.aibutlerbrian.tuya.LightingRoom
import com.example.aibutlerbrian.tuya.TuyaIrKey
import com.example.aibutlerbrian.tuya.TuyaIrRemoteInfo
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrianVoiceCommandRouterTest {

    @Test
    fun matchesCinemaOnPhrases() {
        assertEquals(BrianVoiceIntent.CINEMA_ON, BrianVoiceCommandRouter.matchIntent("cinema mode"))
        assertEquals(BrianVoiceIntent.CINEMA_ON, BrianVoiceCommandRouter.matchIntent("Cinema Mode!"))
        assertEquals(BrianVoiceIntent.CINEMA_ON, BrianVoiceCommandRouter.matchIntent("Hey Brian, movie time"))
    }

    @Test
    fun matchesGoodnightEveningAndFilmsScenes() {
        assertEquals(BrianVoiceIntent.SCENE, BrianVoiceCommandRouter.matchIntent("goodnight"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.GOODNIGHT), BrianVoiceCommandRouter.matchCommand("goodnight"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.GOODNIGHT), BrianVoiceCommandRouter.matchCommand("Good Night"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.GOODNIGHT), BrianVoiceCommandRouter.matchCommand("bedtime"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.GOODNIGHT), BrianVoiceCommandRouter.matchCommand("Hey Brian, bedtime"))

        assertEquals(BrianVoiceIntent.SCENE, BrianVoiceCommandRouter.matchIntent("evening"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.EVENING), BrianVoiceCommandRouter.matchCommand("evening"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.EVENING), BrianVoiceCommandRouter.matchCommand("evening mode"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.EVENING), BrianVoiceCommandRouter.matchCommand("Hey Brian, Evening Mode please"))

        assertEquals(BrianVoiceIntent.SCENE, BrianVoiceCommandRouter.matchIntent("films"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.FILMS), BrianVoiceCommandRouter.matchCommand("films"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.FILMS), BrianVoiceCommandRouter.matchCommand("film mode"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.FILMS), BrianVoiceCommandRouter.matchCommand("movie mode"))
        assertEquals(BrianVoiceCommand.Scene(BrianVoiceScene.FILMS), BrianVoiceCommandRouter.matchCommand("Hey Brian, Movie Mode"))
    }

    @Test
    fun matchesGenrePresetVoiceAliasesIncludingJungleAndUnderwater() {
        assertEquals(
            BrianVoiceCommand.CinemaPresetCommand(CinemaPreset.WILDLIFE),
            BrianVoiceCommandRouter.matchCommand("jungle"),
        )
        assertEquals(
            BrianVoiceCommand.CinemaPresetCommand(CinemaPreset.WILDLIFE),
            BrianVoiceCommandRouter.matchCommand("jungle lighting"),
        )
        assertEquals(
            BrianVoiceCommand.CinemaPresetCommand(CinemaPreset.WILDLIFE),
            BrianVoiceCommandRouter.matchCommand("Hey Brian, turn on jungle lighting please"),
        )
        assertEquals(
            BrianVoiceCommand.CinemaPresetCommand(CinemaPreset.WILDLIFE),
            BrianVoiceCommandRouter.matchCommand("wildlife"),
        )
        assertEquals(
            BrianVoiceCommand.CinemaPresetCommand(CinemaPreset.DOCS),
            BrianVoiceCommandRouter.matchCommand("underwater"),
        )
        assertEquals(
            BrianVoiceCommand.CinemaPresetCommand(CinemaPreset.DOCS),
            BrianVoiceCommandRouter.matchCommand("Hey Brian, underwater lighting"),
        )
        assertEquals(
            BrianVoiceCommand.CinemaPresetCommand(CinemaPreset.DOCS),
            BrianVoiceCommandRouter.matchCommand("docs mode"),
        )
        assertEquals(
            BrianVoiceCommand.CinemaPresetCommand(CinemaPreset.HORROR),
            BrianVoiceCommandRouter.matchCommand("horror lighting"),
        )
        // TV app launches like DocPlay & Red Bull TV remain unaffected
        assertEquals(
            BrianVoiceCommand.TvAppLaunch("DocPlay", "https://www.docplay.com"),
            BrianVoiceCommandRouter.matchCommand("open docplay"),
        )
        assertEquals(
            BrianVoiceCommand.TvAppLaunch("Red Bull TV", "https://www.redbull.com/tv"),
            BrianVoiceCommandRouter.matchCommand("open red bull"),
        )
    }

    @Test
    fun matchesCinemaOffPhrases() {
        assertEquals(BrianVoiceIntent.CINEMA_OFF, BrianVoiceCommandRouter.matchIntent("cinema off"))
        assertEquals(BrianVoiceIntent.CINEMA_OFF, BrianVoiceCommandRouter.matchIntent("Cinema Mode Off"))
        assertEquals(BrianVoiceIntent.CINEMA_OFF, BrianVoiceCommandRouter.matchIntent("exit cinema"))
        assertEquals(BrianVoiceIntent.CINEMA_OFF, BrianVoiceCommandRouter.matchIntent("turn off cinema mode"))
    }

    @Test
    fun matchesIntermissionAndPausePhrases() {
        assertEquals(BrianVoiceIntent.INTERMISSION, BrianVoiceCommandRouter.matchIntent("intermission"))
        assertEquals(BrianVoiceIntent.INTERMISSION, BrianVoiceCommandRouter.matchIntent("Toggle Intermission"))
        assertEquals(BrianVoiceIntent.PAUSE, BrianVoiceCommandRouter.matchIntent("pause"))
        assertEquals(BrianVoiceIntent.PAUSE, BrianVoiceCommandRouter.matchIntent("Pause the TV"))
    }

    @Test
    fun matchesAllLightsPhrases() {
        assertEquals(BrianVoiceCommand.AllLights(turnOn = true), BrianVoiceCommandRouter.matchCommand("lights on"))
        assertEquals(BrianVoiceCommand.AllLights(turnOn = true), BrianVoiceCommandRouter.matchCommand("Turn lights on please"))
        assertEquals(BrianVoiceCommand.AllLights(turnOn = true), BrianVoiceCommandRouter.matchCommand("turn on all lights"))
        assertEquals(BrianVoiceCommand.AllLights(turnOn = true), BrianVoiceCommandRouter.matchCommand("Hey Brian, turn on all the lights"))
        assertEquals(BrianVoiceCommand.AllLights(turnOn = false), BrianVoiceCommandRouter.matchCommand("lights off"))
        assertEquals(BrianVoiceCommand.AllLights(turnOn = false), BrianVoiceCommandRouter.matchCommand("turn off all lights"))
        assertEquals(BrianVoiceCommand.AllLights(turnOn = false), BrianVoiceCommandRouter.matchCommand("switch all lights off"))
    }

    @Test
    fun matchesNamedLightsAndGroups() {
        assertEquals(
            BrianVoiceCommand.LightDevice(targetName = "spots", turnOn = false),
            BrianVoiceCommandRouter.matchCommand("turn off spots")
        )
        assertEquals(
            BrianVoiceCommand.LightDevice(targetName = "spot", turnOn = true),
            BrianVoiceCommandRouter.matchCommand("turn on spot")
        )
        assertEquals(
            BrianVoiceCommand.LightDevice(targetName = "spots", turnOn = false),
            BrianVoiceCommandRouter.matchCommand("Hey Brian, spots off please")
        )
        assertEquals(
            BrianVoiceCommand.LightDevice(targetName = "little lamp", turnOn = true),
            BrianVoiceCommandRouter.matchCommand("turn the little lamp on")
        )
        assertEquals(
            BrianVoiceCommand.LightDevice(targetName = "bedroom lights", turnOn = false),
            BrianVoiceCommandRouter.matchCommand("turn off bedroom lights")
        )
        assertEquals(
            LightingRoom.BEDROOM,
            BrianVoiceCommandRouter.resolveRoomGroupQuery("bedroom lights")
        )
        assertEquals(
            LightingRoom.LIVING_ROOM,
            BrianVoiceCommandRouter.resolveRoomGroupQuery("living room lights")
        )
    }

    @Test
    fun scoresSyncedLightNamesFlexibly() {
        assertTrue(BrianVoiceCommandRouter.matchLightDeviceScore("spots", "Spots") >= 95)
        assertTrue(BrianVoiceCommandRouter.matchLightDeviceScore("spot", "Spots") >= 95)
        assertTrue(BrianVoiceCommandRouter.matchLightDeviceScore("spots", "Spot 1") >= 85)
        assertTrue(BrianVoiceCommandRouter.matchLightDeviceScore("spotlights", "Spots") >= 65)
        assertTrue(BrianVoiceCommandRouter.matchLightDeviceScore("little lamp", "Little Lamp") >= 95)
        assertEquals(0, BrianVoiceCommandRouter.matchLightDeviceScore("spots", "Kitchen Strip"))
    }

    @Test
    fun matchesTvPowerAndChannelsForTuyaIr() {
        assertEquals(BrianVoiceCommand.TvPower(turnOn = false), BrianVoiceCommandRouter.matchCommand("tv off"))
        assertEquals(BrianVoiceCommand.TvPower(turnOn = false), BrianVoiceCommandRouter.matchCommand("TV Off"))
        assertEquals(BrianVoiceCommand.TvPower(turnOn = false), BrianVoiceCommandRouter.matchCommand("turn off the tv"))
        assertEquals(BrianVoiceCommand.TvPower(turnOn = false), BrianVoiceCommandRouter.matchCommand("turn the tv off"))
        assertEquals(BrianVoiceCommand.TvPower(turnOn = true), BrianVoiceCommandRouter.matchCommand("tv on"))
        assertEquals(BrianVoiceCommand.TvPower(turnOn = true), BrianVoiceCommandRouter.matchCommand("turn on the tv"))
        assertEquals(BrianVoiceCommand.TvChannelStep(up = true), BrianVoiceCommandRouter.matchCommand("channel up"))
        assertEquals(BrianVoiceCommand.TvChannelStep(up = true), BrianVoiceCommandRouter.matchCommand("next channel"))
        assertEquals(BrianVoiceCommand.TvChannelStep(up = false), BrianVoiceCommandRouter.matchCommand("channel down"))
        assertEquals(BrianVoiceCommand.TvChannelStep(up = false), BrianVoiceCommandRouter.matchCommand("previous channel"))
    }

    @Test
    fun resolvesTuyaIrChannelKeys() {
        val remote = TuyaIrRemoteInfo(
            infraredId = "hub1",
            categoryId = 2,
            remoteIndex = 100,
            keys = listOf(
                TuyaIrKey(key = "Power", keyId = 1, keyName = "Power"),
                TuyaIrKey(key = "Vol+", keyId = 2, keyName = "Volume Up"),
                TuyaIrKey(key = "CH+", keyId = 3, keyName = "CH+"),
                TuyaIrKey(key = "CH-", keyId = 4, keyName = "CH-"),
            )
        )
        assertEquals("CH+", remote.resolveChannelKey(up = true)?.key)
        assertEquals("CH-", remote.resolveChannelKey(up = false)?.key)
    }

    @Test
    fun matchesAndroidTvNumbersVolumeMuteAndNav() {
        assertEquals(BrianVoiceCommand.TvChannelNumber("101"), BrianVoiceCommandRouter.matchCommand("channel 101"))
        assertEquals(BrianVoiceCommand.TvChannelNumber("4"), BrianVoiceCommandRouter.matchCommand("channel four"))
        assertEquals(BrianVoiceCommand.TvChannelNumber("101"), BrianVoiceCommandRouter.matchCommand("go to channel one zero one"))
        assertEquals(BrianVoiceCommand.TvVolume(up = true, steps = 1), BrianVoiceCommandRouter.matchCommand("volume up"))
        assertEquals(BrianVoiceCommand.TvVolume(up = false, steps = 3), BrianVoiceCommandRouter.matchCommand("turn the volume down by 3"))
        assertEquals(BrianVoiceCommand.TvMute, BrianVoiceCommandRouter.matchCommand("mute the tv"))
        assertEquals(BrianVoiceCommand.TvNav(AndroidTvKey.DPadLeft, "Left"), BrianVoiceCommandRouter.matchCommand("tv left"))
        assertEquals(BrianVoiceCommand.TvNav(AndroidTvKey.DPadCenter, "OK"), BrianVoiceCommandRouter.matchCommand("press ok"))
        assertEquals(BrianVoiceCommand.TvNav(AndroidTvKey.Back, "Back"), BrianVoiceCommandRouter.matchCommand("go back"))
        assertEquals(BrianVoiceCommand.TvNav(AndroidTvKey.Home, "Home"), BrianVoiceCommandRouter.matchCommand("tv home"))
    }

    @Test
    fun matchesDiscoveryPlusAndUkTvAppDeepLinks() {
        val discoveryExpected = BrianVoiceCommand.TvAppLaunch(
            appLabel = "discovery+",
            launchTarget = "https://www.discoveryplus.com/",
        )
        assertEquals(discoveryExpected, BrianVoiceCommandRouter.matchCommand("open Discovery Plus"))
        assertEquals(discoveryExpected, BrianVoiceCommandRouter.matchCommand("open discovery+"))
        assertEquals(discoveryExpected, BrianVoiceCommandRouter.matchCommand("discovery+"))
        assertEquals(discoveryExpected, BrianVoiceCommandRouter.matchCommand("Hey Brian, launch discovery plus on the TV"))

        assertEquals(
            BrianVoiceCommand.TvAppLaunch("Netflix", "https://www.netflix.com/title"),
            BrianVoiceCommandRouter.matchCommand("open netflix")
        )
        assertEquals(
            BrianVoiceCommand.TvAppLaunch("YouTube", "https://www.youtube.com"),
            BrianVoiceCommandRouter.matchCommand("open youtube")
        )
        assertEquals(
            BrianVoiceCommand.TvAppLaunch("Prime Video", "https://app.primevideo.com"),
            BrianVoiceCommandRouter.matchCommand("open prime video")
        )
        assertEquals(
            BrianVoiceCommand.TvAppLaunch("Disney+", "https://www.disneyplus.com"),
            BrianVoiceCommandRouter.matchCommand("open disney+")
        )
        assertEquals(
            BrianVoiceCommand.TvAppLaunch("BBC iPlayer", "https://www.bbc.co.uk/iplayer"),
            BrianVoiceCommandRouter.matchCommand("open bbc iplayer")
        )
    }

    @Test
    fun encodesAppLinkLaunchRequestWithField90AndInnerField1() {
        assertEquals(
            "https://www.discoveryplus.com/",
            RemoteMessage.AppLinkLaunchRequest.resolveDeepLink("com.discovery.dplay")
        )
        assertEquals(
            "https://www.discoveryplus.com/",
            RemoteMessage.AppLinkLaunchRequest.resolveDeepLink("market://launch?id=com.discovery.dplay")
        )
        assertEquals(
            "https://www.netflix.com/title",
            RemoteMessage.AppLinkLaunchRequest.resolveDeepLink("com.netflix.ninja")
        )
        assertEquals(
            "https://www.disneyplus.com",
            RemoteMessage.AppLinkLaunchRequest.resolveDeepLink("com.disney.disneyplus")
        )

        val encoded = RemoteMessage.AppLinkLaunchRequest("com.discovery.dplay").encode()
        // Outer RemoteMessage field 90 wire type 2 => (90 << 3) | 2 = 722 = 0xD2 0x05
        assertEquals(0xD2.toByte(), encoded[0])
        assertEquals(0x05.toByte(), encoded[1])
        // Inner RemoteAppLinkLaunchRequest field 1 wire type 2 => (1 << 3) | 2 = 0x0A
        assertEquals(0x0A.toByte(), encoded[3])

        val decoded = RemoteMessage.decode(encoded)
        assertEquals(
            RemoteMessage.AppLinkLaunchRequest("https://www.discoveryplus.com/"),
            decoded
        )
    }

    @Test
    fun computesLightingAutomationDelayAndFormatting() {
        val zone = ZoneId.of("Europe/London")
        val now = ZonedDateTime.of(2026, 12, 7, 18, 0, 0, 0, zone)
        // 19:00 same day = 1 hour (3,600,000 ms)
        assertEquals(
            3_600_000L,
            LightingAutomationManager.computeInitialDelayMillis(19, 0, now)
        )
        // 17:00 already passed -> tomorrow at 17:00 = 23 hours
        assertEquals(
            23L * 3_600_000L,
            LightingAutomationManager.computeInitialDelayMillis(17, 0, now)
        )

        val evening = LightingAutomation(
            id = "evening",
            name = "Evening Lights On",
            enabled = true,
            hour = 19,
            minute = 5,
            turnOn = true,
            targetScope = AutomationTargetScope.LIVING_ROOM,
        )
        assertEquals("19:05", evening.formattedTime())
        assertEquals("Living Room", evening.targetDescription())
    }

    @Test
    fun returnsNullForUnmatchedPhrases() {
        assertNull(BrianVoiceCommandRouter.matchIntent(""))
        assertNull(BrianVoiceCommandRouter.matchIntent("what is the weather"))
        assertNull(BrianVoiceCommandRouter.matchIntent("what is on tv"))
        assertNull(BrianVoiceCommandRouter.matchIntent("add milk to food shopping"))
    }
}
