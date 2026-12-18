package app.kairo.core

import app.kairo.l10n.L
import app.kairo.l10n.Lang
import app.kairo.system.LocalBriefText
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

/** Behaviour fixes 1, 2, 3, 4 and 5: language mirror, brief intent, closing question, "ready" claims, brief layout. */
class BehaviourTest {
    // ---- 1. Hinglish in, Hinglish out
    @Test fun detectsTheUsersLanguage() {
        val hinglish = listOf("Daily brief bhejna", "mujhe kal ki meeting yaad dila dena", "Kya aaj baarish hogi?", "ek PDF bana do climate change pe",
            "bhai iska research karke batao", "Swiggy se khana mangwao", "kitne ka hai ye phone", "I want to know kya hai ye", "theek hai, kal subah 8 baje")
        val english = listOf("Send me the daily brief", "What is the weather today?", "Can you make a PDF on climate change?", "Compare iPhone 16 and Pixel 9",
            "I do not know what to do", "Book a table for two", "Is the train on time",
            "Give me three tips to wake up early", "tell me about solar subsidy", "best phone under 20000")
        val hindi = listOf("आज का मौसम कैसा है?", "मुझे कल याद दिलाना")
        hinglish.forEach { assertEquals(it, Lang.Hinglish, LangDetect.of(it)) }
        english.forEach { assertEquals(it, Lang.English, LangDetect.of(it)) }
        hindi.forEach { assertEquals(it, Lang.Hindi, LangDetect.of(it)) }
        assertNull("one neutral word: use the app setting", LangDetect.of("ok"))
        assertNull(LangDetect.of("👍"))
    }

    // ---- 2. Never ask what the app already knows
    @Test fun briefRequestsAreRecognised() {
        listOf("Daily brief bhejna", "aaj ka brief dikhao", "brief", "Send my brief", "today's brief please", "brief bhej do", "morning brief", "दैनिक ब्रीफ भेजो").forEach { assertTrue(it, Intents.isBrief(it)) }
        listOf("brief me about the budget", "a brief history of India", "write a brief email to Rahul", "summary of the meeting").forEach { assertFalse(it, Intents.isBrief(it)) }
        assertTrue(Intents.wantsDaily("Daily brief bhejna")); assertTrue(Intents.wantsDaily("roz subah bhejo")); assertFalse(Intents.wantsDaily("aaj ka brief"))
    }

    // ---- 3. Research: no closing "want me to open a page?" question
    @Test fun closingQuestionIsRemovedButTheAnswerStays() {
        val a = "## Result\n- Pixel 9 is lighter [1]\n- iPhone 16 lasts longer [2]\n\nKya main inme se koi page khol doon?"
        assertEquals("## Result\n- Pixel 9 is lighter [1]\n- iPhone 16 lasts longer [2]", Intents.stripClosingQuestion(a))
        assertEquals("Done [1].", Intents.stripClosingQuestion("Done [1].\n\nWould you like me to open one of these pages?"))
        assertEquals("Done.", Intents.stripClosingQuestion("Done.\n---\nWant me to open the source link?"))
        // Seen on the emulator: a closing offer with no question mark.
        assertEquals("Official site 403 de raha hai [1].", Intents.stripClosingQuestion("Official site 403 de raha hai [1].\n\nAgar aap chahte hain toh main general PM Surya Ghar subsidy details bata sakta hoon."))
        assertEquals("Done [1].", Intents.stripClosingQuestion("Done [1].\n\nIf you'd like, I can compare more phones."))
        val q = "Kaunsa phone lena hai, Pixel ya iPhone?"
        assertEquals("a single question that IS the answer stays", q, Intents.stripClosingQuestion(q))
        assertEquals("Budget kitna hai?\nPhir main options dikhata hoon.", Intents.stripClosingQuestion("Budget kitna hai?\nPhir main options dikhata hoon."))
        assertTrue(Intents.isResearch("iPhone 16 vs Pixel 9 compare karo")); assertTrue(Intents.isResearch("research on solar subsidy in Rajasthan")); assertFalse(Intents.isResearch("hi kaise ho"))
    }

    // ---- 4. Files: "ready" only when a file exists
    @Test fun readyClaimsAreDetected() {
        assertTrue(Intents.claimsFileReady("Aapki PDF ready hai!")); assertTrue(Intents.claimsFileReady("Here's your PDF on climate change"))
        assertTrue(Intents.claimsFileReady("Report bana diya, file Make mein hai")); assertFalse(Intents.claimsFileReady("Mausam saaf hai, 31°C"))
        assertFalse(Intents.claimsFileReady("Main ready hoon, batao kya karna hai"))
    }

    // ---- wide tables become cards
    @Test fun wideTablesBecomeCards() {
        assertTrue(MdText.tableAsCards(5, 900f, 340f)); assertFalse(MdText.tableAsCards(3, 900f, 340f)); assertFalse(MdText.tableAsCards(4, 360f, 340f))
    }

    // ---- 5. Daily brief: empty sections hidden, the clash once, with its buttons' data
    private val z = ZoneId.of("Asia/Kolkata")
    private fun at(h: Int, m: Int = 0) = java.time.LocalDate.of(2026, 12, 18).atTime(h, m).atZone(z).toInstant().toEpochMilli()

    @Test fun briefHidesEmptySectionsAndShowsTheClashOnce() {
        L.lang = Lang.Hinglish
        val ev = listOf(CalEvent("11@1", "Standup", at(10), at(11)), CalEvent("12@2", "Dentist", at(10, 30), at(11, 30)), CalEvent("13@3", "Gym", at(18), at(19)))
        val b = BriefComposer.compose(BriefInput(ev, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), z), LocalBriefText)
        val md = b.markdown
        assertFalse("no 'nothing here' lines", md.contains(LocalBriefText.none))
        listOf(LocalBriefText.hEmails, LocalBriefText.hTasks, LocalBriefText.hMoney, LocalBriefText.hProud).forEach { assertFalse("empty section $it is hidden", md.contains("## $it")) }
        assertTrue(md.contains("## " + LocalBriefText.hCalendar))
        assertEquals("the clash appears exactly once", 1, Regex("Standup.*Dentist|Dentist.*Standup").findAll(md.lines().filter { "[!clash]" in it || "[!warning]" in it }.joinToString("\n")).count())
        assertEquals(1, md.lines().count { "[!clash]" in it }); assertFalse(md.contains("[!warning]"))
        val k = BriefComposer.parseClash(md.lines().first { "[!clash]" in it }.substringAfter("[!clash]").trim())!!
        assertEquals("Standup", k.a); assertEquals("Dentist", k.b); assertEquals("10:30", k.at); assertEquals("11@1", k.idA); assertEquals("12@2", k.idB)
        assertTrue("content first: the glance and the clash come before the calendar list", md.indexOf("[!clash]") < md.indexOf("## " + LocalBriefText.hCalendar))
        assertFalse("plain text never shows the raw clash fields", MdText.strip(md).contains("¦"))
        assertTrue(MdText.strip(md).contains("Standup × Dentist · 10:30"))
        assertEquals("glance lists only non-zero counts", "Aaj 3 meeting.", b.glance)
    }

    @Test fun anEmptyDayIsOneCalmLine() {
        L.lang = Lang.Hinglish
        val b = BriefComposer.compose(BriefInput(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), z), LocalBriefText)
        assertFalse(b.markdown.contains("## "))
        // Seen on the emulator: the calm line came twice (glance + body).
        assertEquals("calm line exactly once", 1, b.markdown.split(LocalBriefText.calm).size - 1)
    }

    /** Seen on the CI emulator: a solar subsidy search came back with bank help pages and pizza places. */
    @Test fun unrelatedSearchResultsAreNotSources() {
        val q = "PM Surya Ghar rooftop solar subsidy Rajasthan amount"
        assertTrue(Relevance.relevant(q, "PM Surya Ghar: Muft Bijli Yojana", "Subsidy of Rs 30,000 per kW", "https://pmsuryaghar.gov.in/"))
        assertTrue(Relevance.relevant(q, "Rajasthan rooftop solar subsidy 2026", "Apply via the national portal", "https://example.in/a"))
        assertFalse(Relevance.relevant(q, "Pizza - Wikipedia", "Pizza is an Italian dish", "https://en.m.wikipedia.org/wiki/Pizza"))
        assertFalse(Relevance.relevant(q, "HDFC Customer Care Number", "24x7 toll free", "https://www.hdfc.bank.in/contact-us/customer-care"))
        assertFalse(Relevance.relevant(q, "Ritika Singh - IMDb", "Actress", "https://www.imdb.com/name/nm3277309/"))
        // Hindi queries in Devanagari are not filtered (the words can't be matched against English pages).
        assertTrue(Relevance.relevant("सोलर सब्सिडी", "Anything", "", "https://x.in"))
    }
}
