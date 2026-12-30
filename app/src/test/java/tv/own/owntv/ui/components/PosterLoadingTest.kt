package tv.own.owntv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PosterLoadingTest {
    private fun tmdb(size: String) = "https://image.tmdb.org/t/p/$size/abc123.jpg"

    @Test
    fun `a grid poster is asked for in the size that fills its tile`() {
        assertEquals(tmdb("w342"), tmdbUrlFor(tmdb("w600_and_h900_bestv2"), 230, 345))
        assertEquals(tmdb("w185"), tmdbUrlFor(tmdb("w500"), 120, 180))
        // Cropped to a taller tile, the height decides.
        assertEquals(tmdb("w500"), tmdbUrlFor(tmdb("w780"), 230, 600))
    }

    @Test
    fun `a picture that is not larger than its place is left alone`() {
        assertNull(tmdbUrlFor(tmdb("w342"), 300, 450))
        assertNull(tmdbUrlFor(tmdb("w185"), 300, 450))
        assertNull(tmdbUrlFor(tmdb("original"), 1920, 1080))
    }

    @Test
    fun `a backdrop keeps enough height in an upright place`() {
        assertEquals(tmdb("w780"), tmdbUrlFor(tmdb("w1280"), 640, 360))
        assertEquals(tmdb("w1280"), tmdbUrlFor(tmdb("original"), 300, 450))
    }

    @Test
    fun `other links are never changed`() {
        assertNull(tmdbUrlFor("http://panel.example:8080/images/w500/abc.jpg", 100, 150))
        assertNull(tmdbUrlFor("https://image.tmdb.org/t/p/h632/abc.jpg", 100, 150))
        assertNull(tmdbUrlFor("https://image.tmdb.org/t/p/w500/abc.svg", 100, 150))
    }

    @Test
    fun `the next titles are fetched in the direction of travel and inside the list`() {
        assertEquals(24..39, preloadRange(first = 8, last = 23, count = 200_632, ahead = 16, up = false))
        assertEquals(24..29, preloadRange(first = 8, last = 23, count = 30, ahead = 16, up = false))
        assertEquals(0..7, preloadRange(first = 8, last = 23, count = 30, ahead = 16, up = true))
        assertEquals(true, preloadRange(first = 0, last = 9, count = 10, ahead = 16, up = false).isEmpty())
    }
}
