package com.example.aibutlerbrian.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrianVoiceCommandRouterTest {

    @Test
    fun matchesCinemaOnPhrases() {
        assertEquals(BrianVoiceIntent.CINEMA_ON, BrianVoiceCommandRouter.matchIntent("cinema mode"))
        assertEquals(BrianVoiceIntent.CINEMA_ON, BrianVoiceCommandRouter.matchIntent("Cinema Mode!"))
        assertEquals(BrianVoiceIntent.CINEMA_ON, BrianVoiceCommandRouter.matchIntent("Hey Brian, movie time"))
    }

    @Test
    fun matchesCinemaOffPhrases() {
        assertEquals(BrianVoiceIntent.CINEMA_OFF, BrianVoiceCommandRouter.matchIntent("cinema off"))
        assertEquals(BrianVoiceIntent.CINEMA_OFF, BrianVoiceCommandRouter.matchIntent("Cinema Mode Off"))
        assertEquals(BrianVoiceIntent.CINEMA_OFF, BrianVoiceCommandRouter.matchIntent("lights on"))
        assertEquals(BrianVoiceIntent.CINEMA_OFF, BrianVoiceCommandRouter.matchIntent("Turn lights on please"))
    }

    @Test
    fun matchesIntermissionAndPausePhrases() {
        assertEquals(BrianVoiceIntent.INTERMISSION, BrianVoiceCommandRouter.matchIntent("intermission"))
        assertEquals(BrianVoiceIntent.INTERMISSION, BrianVoiceCommandRouter.matchIntent("Toggle Intermission"))
        assertEquals(BrianVoiceIntent.PAUSE, BrianVoiceCommandRouter.matchIntent("pause"))
        assertEquals(BrianVoiceIntent.PAUSE, BrianVoiceCommandRouter.matchIntent("Pause the TV"))
    }

    @Test
    fun matchesTvOffPhrases() {
        assertEquals(BrianVoiceIntent.TV_OFF, BrianVoiceCommandRouter.matchIntent("tv off"))
        assertEquals(BrianVoiceIntent.TV_OFF, BrianVoiceCommandRouter.matchIntent("TV Off"))
        assertEquals(BrianVoiceIntent.TV_OFF, BrianVoiceCommandRouter.matchIntent("turn off the tv"))
        assertEquals(BrianVoiceIntent.TV_OFF, BrianVoiceCommandRouter.matchIntent("turn the tv off"))
    }

    @Test
    fun returnsNullForUnmatchedPhrases() {
        assertNull(BrianVoiceCommandRouter.matchIntent(""))
        assertNull(BrianVoiceCommandRouter.matchIntent("what is the weather"))
    }
}
