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
            // Master prompt v3: zero occurrences of "Cairn" in anything the user sees.
            if ("cairn" in t) bad += "${e.key}/$l mentions Cairn"
        }
        // Source scan for hard-coded text that slipped past the localization file.
        val root = File("src/main/java/app/kairo")
        root.walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            val txt = f.readText().lowercase()
            typos.filter { it in txt }.forEach { bad += "${f.name} contains typo '$it'" }
            // Text sent to the model must not name it either, or the model repeats it to the user.
            Regex("\"[^\"\\n]*cairn[^\"\\n]*\"").findAll(txt).map { it.value }.filterNot { it.startsWith("\"app.cairn.") || it == BROWSER_APK_URL }
                .forEach { bad += "${f.name} has a string literal naming Cairn: $it" }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    private companion object {
        // Not shown to the user: the browser's package id and its download link. The GitHub repo and the
        // release asset are still named that way; renaming them would break existing installs and links.
        const val BROWSER_APK_URL = "\"https://github.com/jangidpranshu1989-create/cairn/releases/latest/download/cairn-android.apk\""
    }

    @Test fun formattingFillsPlaceholders() {
        L.lang = Lang.English
        assertEquals("Good morning, Pranshu", S.goodMorning("Pranshu"))
        L.lang = Lang.Hinglish
    }
}
