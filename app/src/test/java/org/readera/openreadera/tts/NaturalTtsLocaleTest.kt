package org.readera.openreadera.tts

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class NaturalTtsLocaleTest {

    @Test
    fun detectsSpanishEnglishFrenchAndGerman() {
        assertEquals(
            "es",
            NaturalTtsPlayer.detectLocale("El perro corre por la calle con una pelota para jugar.").language
        )
        assertEquals(
            "en",
            NaturalTtsPlayer.detectLocale("The quick brown fox jumps over the lazy dog with that ball.").language
        )
        assertEquals(
            "fr",
            NaturalTtsPlayer.detectLocale("Le chat est dans la maison pour jouer avec une balle.").language
        )
        assertEquals(
            "de",
            NaturalTtsPlayer.detectLocale("Der Hund und die Katze sind nicht auf dem Tisch mit einem Ball.").language
        )
    }

    @Test
    fun fallsBackOnShortOrAmbiguousText() {
        val fallback = Locale.CANADA_FRENCH
        assertEquals(fallback, NaturalTtsPlayer.detectLocale("12345", fallback))
        assertEquals(fallback, NaturalTtsPlayer.detectLocale("hi", fallback))
    }
}
