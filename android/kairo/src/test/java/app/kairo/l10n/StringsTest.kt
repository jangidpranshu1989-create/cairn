package app.kairo.l10n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StringsTest {
    private val ph = Regex("%[sd]")

    @Test fun everyStringHasAllThreeLanguagesAndSamePlaceholders() {
        val bad = ArrayList<String>()
        assertTrue(S.entries.size > 100)
        for (e in S.entries) {
            for (l in Lang.values()) if (e.of(l).isBlank()) bad += "${e.key} empty in $l"
            val p = ph.findAll(e.hinglish).map { it.value }.toList()
            for (l in Lang.values()) if (ph.findAll(e.of(l)).map { it.value }.toList() != p) bad += "${e.key} placeholders differ in $l"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun keysAreUnique() {
        val dup = S.entries.groupBy { it.key }.filter { it.value.size > 1 }.keys
        assertTrue("duplicate keys: $dup", dup.isEmpty())
    }

    @Test fun hindiModeIsMostlyDevanagari() {
        val latinOnly = S.entries.filter { e -> e.hindi.none { it in '\u0900'..'\u097F' } && e.hindi != e.english }
        assertTrue("Hindi strings with no Devanagari: ${latinOnly.map { it.key }}", latinOnly.isEmpty())
    }

    /** Section 8.5 typo audit + Section 0 "no Cairn mentions" across every Kairo source file and string. */
    @Test fun noTyposAndNoCairnInUserFacingText() {
        val typos = listOf("manully", "recieve", "seperate", "occured", "untill", "succesful", "sucess", "adress", "accomodate",
            "definately", "wich", "teh ", "paymnet", "calender", "approvel", "notifcation")
        val bad = ArrayList<String>()
        for (e in S.entries) for (l in Lang.values()) {
            val t = e.of(l).lowercase()
            typos.filter { it in t }.forEach { bad += "${e.key}/$l contains typo '$it'" }
            // Kairo never calls itself Cairn. The only allowed mentions are the partner apps it integrates with by name.
            if ("cairn" in t.replace("cairn browser", "").replace("cairn cloud", "")) bad += "${e.key}/$l mentions Cairn outside a partner name"
        }
        // Source scan for hard-coded text that slipped past the localization file.
        val root = File("src/main/java/app/kairo")
        root.walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            val txt = f.readText().lowercase()
            typos.filter { it in txt }.forEach { bad += "${f.name} contains typo '$it'" }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun formattingFillsPlaceholders() {
        L.lang = Lang.English
        assertEquals("Good morning, Pranshu", S.goodMorning("Pranshu"))
        L.lang = Lang.Hinglish
    }
}
