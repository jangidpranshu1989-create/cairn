package app.cairn.chat

import androidx.compose.runtime.Composable
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cairn.chat.data.*
import app.cairn.chat.ui.*
import com.android.resources.NightMode
import org.json.JSONObject
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ChatShots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6.copy(nightMode = NightMode.NIGHT, softButtons = false), maxPercentDifference = 1.0)

    @Before fun setup() {
        val f = Store::class.java.getDeclaredField("sp"); f.isAccessible = true; f.set(Store, MemPrefs())
        val m = Store::class.java.getDeclaredMethod("setMode", Mode::class.java); m.isAccessible = true; m.invoke(Store, Mode.GUEST)
        Chat.messages.clear(); Chat.live.clear(); Voice.open = false; Ui.attachments.clear(); Ui.uploads.clear(); Recorder.active = false; Recorder.bars.clear()
    }

    private fun shot(dark: Boolean = true, c: @Composable () -> Unit) {
        Store.theme = if (dark) "dark" else "light"
        // Entrance animations don't tick in a snapshot, so render their settled state.
        paparazzi.snapshot { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalInspectionMode provides true) { ChatTheme { c() } } }
    }

    @Test fun home() = shot { ChatScreen() }
    @Test fun homeLight() = shot(false) { ChatScreen() }

    private fun convo() {
        Chat.title = "Ladakh trip photos"
        Chat.messages += Msg("u1", "user", "Ladakh ki kuch achhi photos dikha")
        val a = Msg("a1", "assistant", "Ye lo, Ladakh ki kuch shandaar tasveerein. Pangong lake wali toh ekdum dreamy hai. Koi specific jagah dekhni ho to bata.")
        a.steps += Step("s1", "Finding photos of “ladakh landscape”", "done")
        repeat(4) { i -> a.images += Img("i$i", "https://example.invalid/$i.jpg", true, "Ladakh", 1200, 800, "Photographer $i · Pexels", "", "Pexels License", true) }
        a.suggestions += listOf("Pangong lake ki photos", "Ladakh trip ka plan bana", "Best time to visit?")
        Chat.messages += a
        Chat.messages += Msg("u2", "user", "Python seekhne ka 30 din ka plan PDF mein bana de")
        val b = Msg(null, "assistant", ""); b.streaming = true
        Chat.messages += b
    }
    @Test fun photosLast() { convo(); Chat.messages.removeAt(Chat.messages.size - 1); Chat.messages.removeAt(Chat.messages.size - 1); shot { ChatScreen() } }
    @Test fun thinking() { Chat.messages += Msg("u2", "user", "Python seekhne ka plan bana de"); Chat.messages += Msg(null, "assistant", "").also { it.streaming = true }; shot { ChatScreen() } }
    @Test fun thinkingSteps() {
        Chat.messages += Msg("u2", "user", "github.com/cairn release check kar aur bata kya naya hai")
        Chat.messages += Msg(null, "assistant", "").also {
            it.streaming = true
            it.steps += Step("s1", "Searching the web for “cairn release”", "done")
            it.steps += Step("s2", "Reviewing README.md in the root files", "done")
            it.steps += Step("s3", "Reading the release notes", "run")
            it.sources += Source(1, "Release v1.5.1 · cairn", "https://github.com/cairn/cairn/releases", "github.com", "")
            it.sources += Source(2, "Cairn changelog and docs", "https://docs.cairn.app/changelog", "docs.cairn.app", "")
        }
        shot { ChatScreen() }
    }
    @Test fun thinkingHindi() { Chat.messages += Msg("u2", "user", "इस रिलीज़ में क्या नया है?"); Chat.messages += Msg(null, "assistant", "").also { it.streaming = true }; shot { ChatScreen() } }
    private fun widget(layout: Int, w: Int, h: Int) {
        val d = paparazzi.context.resources.displayMetrics.density
        val host = android.widget.FrameLayout(paparazzi.context).apply { setBackgroundColor(0xFF2A3550.toInt()); setPadding((16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt()) }
        val v = android.view.LayoutInflater.from(paparazzi.context).inflate(layout, host, false)
        host.addView(v, android.widget.FrameLayout.LayoutParams((w * d).toInt(), (h * d).toInt()))
        paparazzi.snapshot(host)
    }
    @Test fun widgetMain() = widget(R.layout.widget_cairn, 340, 150)
    @Test fun widgetReply() = widget(R.layout.widget_reply, 250, 200)
    @Test fun conversation() { convo(); shot { ChatScreen() } }
    @Test fun conversationLight() { convo(); shot(false) { ChatScreen() } }

    @Test fun voiceListening() { Voice.mode = OrbMode.Listening; Voice.level = .6f; Voice.heard = "Aaj Kota mein mausam kaisa hai"; shot { VoiceScreen() } }
    @Test fun voiceSpeaking() { Voice.mode = OrbMode.Speaking; Voice.heard = "Aaj Kota mein mausam kaisa hai"; Voice.reply = "आज कोटा में धूप खिली है, करीब 27 डिग्री। शाम को हल्की ठंडक रहेगी, तो एक हल्की जैकेट रख लेना।"; shot { VoiceScreen() } }
    @Test fun voiceThinking() { Voice.mode = OrbMode.Thinking; Voice.heard = "Tell me a fun fact"; shot { VoiceScreen() } }

    @Test fun streaming() { Chat.messages += Msg("u2", "user", "Ek short motivational line de"); Chat.messages += Msg(null, "assistant", "Har din thoda aage badho, bas ruko mat. Chhote steps hi").also { it.streaming = true }; shot { ChatScreen() } }
    @Test fun attachments() {
        Chat.messages += Msg("u1", "user", "Is deck ka summary de").also { it.attachments += Attach("file", "Q3 Strategy.pptx", "x", fileKind = "presentation", size = 4_200_000); it.attachments += Attach("file", "voice.m4a", "y", fileKind = "voice", duration = 12) }
        Ui.attachments += Attach("file", "report_final.pdf", "z", fileKind = "pdf", size = 1_300_000)
        Ui.uploads += Upload("dataset.zip", "archive").also { it.progress = .42f }
        shot { ChatScreen() }
    }
    @Test fun recording() { Chat.messages += Msg("u1", "user", "hi"); Recorder.active = true; Recorder.seconds = 7; repeat(40) { Recorder.bars += (0.2f + 0.8f * kotlin.math.abs(kotlin.math.sin(it * .6f))) }; shot { ChatScreen() } }
    @Test fun artifact() {
        Chat.title = "To-do app"
        Chat.messages += Msg("u1", "user", "Build a clean to-do app with dark mode")
        val a = Msg("a1", "assistant", "Here's your to-do app. Add tasks, tick them off, filter by status, and everything is saved on your phone.\n\nWant categories or due dates next?\n\n```html\n<button onclick=\"alert(1)\">Hi</button>\n```")
        a.steps += Step("s1", "Building “To-do app”", "done")
        a.arts += Art("a_1", 1, "html", "To-do app", "html", "<!doctype html>\n<html>\n<body></body>\n</html>")
        a.memories += "Is building apps and likes dark mode."
        Chat.messages += a
        shot { ChatScreen() }
    }

    private fun uiAnswer(q: String, text: String, spec: String) {
        Chat.messages += Msg("u1", "user", q)
        Chat.messages += Msg("a1", "assistant", text + "\n\n```ui\n" + spec + "\n```")
        shot { ChatScreen() }
    }
    @Test fun uiCalculator() = uiAnswer("20 lakh ka home loan 8.5% pe 20 saal ka EMI?", "Your EMI is about ₹17,356 a month. Move the sliders to try other numbers.",
        """{"type":"calculator","title":"Home loan EMI","inputs":[{"id":"p","label":"Loan amount","min":100000,"max":10000000,"step":50000,"value":2000000,"prefix":"₹"},{"id":"r","label":"Interest rate","min":5,"max":15,"step":0.1,"value":8.5,"suffix":"%"},{"id":"n","label":"Tenure","min":1,"max":30,"step":1,"value":20,"suffix":"yrs"}],"outputs":[{"label":"Monthly EMI","expr":"p*(r/1200)*(1+r/1200)^(n*12)/((1+r/1200)^(n*12)-1)","prefix":"₹","big":true},{"label":"Total interest","expr":"p*(r/1200)*(1+r/1200)^(n*12)/((1+r/1200)^(n*12)-1)*n*12-p","prefix":"₹"}]}""")
    @Test fun uiChart() = uiAnswer("India GDP growth last 5 years", "Growth bounced back strongly after 2020.",
        """{"type":"chart","kind":"bar","title":"India GDP growth","labels":["FY21","FY22","FY23","FY24","FY25"],"series":[{"name":"Real GDP %","values":[-5.8,9.7,7.0,8.2,6.5]}],"unit":"%"}""")
    @Test fun uiCompare() = uiAnswer("iPhone 17 vs Galaxy S25?", "Both are great; here is the quick view.",
        """{"type":"compare","items":[{"name":"iPhone 17","tag":"Best video","points":["A19 chip","6.3 inch 120Hz"],"pros":["Long updates"],"cons":["Slow charging"]},{"name":"Galaxy S25","tag":"Best value","points":["Snapdragon 8 Elite","6.2 inch"],"pros":["Galaxy AI"],"cons":["Small battery"]}],"verdict":"Pick iPhone for video, Galaxy for value."}""")
    @Test fun uiQuiz() = uiAnswer("Quiz me on planets", "Three quick ones.",
        """{"type":"quiz","title":"Planet quiz","questions":[{"q":"Largest planet?","options":["Earth","Jupiter","Mars"],"answer":1,"explain":"Jupiter is 11x Earth's width."},{"q":"Red planet?","options":["Mars","Venus"],"answer":0}]}""")
    @Test fun uiChecklist() = uiAnswer("Goa trip packing list", "Here's a light packing list.",
        """{"type":"checklist","title":"Goa packing","items":["Sunscreen","Swimwear","Charger","ID card"]}""" + "\n```\n\n```ui\n" + """{"type":"choices","prompt":"Want more?","options":["Add a 3-day plan","Budget tips"]}""")
    @Test fun uiRecipe() = uiAnswer("Paneer butter masala 2 logon ke liye", "Ye lo, 2 logon ke liye. Servings badhao to quantity apne aap badal jayegi.",
        """{"type":"recipe","title":"Paneer butter masala","servings":2,"time":"35 min","ingredients":[{"qty":200,"unit":"g","item":"paneer"},{"qty":2,"unit":"","item":"tomatoes"},{"qty":0.5,"unit":"cup","item":"cream"},{"qty":1,"unit":"tbsp","item":"butter"}],"steps":["Paneer ko halka fry karo","Tomato-onion gravy bhuno","Cream aur paneer daal ke 5 min pakao"]}""")
    @Test fun uiFlashcards() = uiAnswer("Japanese basics ke flashcards bana", "Chalo, A to Z basics. Card palto, phir swipe karke grade karo.",
        """{"type":"flashcards","title":"Japanese basics","lang":"ja-JP","cards":[{"front":"こんにちは","say":"kon-ni-chi-wa","back":"Hello / Good afternoon","hint":"Daytime greeting","example":"こんにちは、田中さん！"},{"front":"ありがとう","say":"a-ri-ga-tou","back":"Thank you"},{"front":"すみません","say":"su-mi-ma-sen","back":"Excuse me / Sorry"}]}""")
    @Test fun uiFormulas() = uiAnswer("Class 10 maths formulas ki sheet", "Ye rahi poori sheet. Try it dabake values badal ke dekho.", "{\"type\": \"formulas\", \"title\": \"Class 10 Maths\", \"groups\": [{\"name\": \"Trigonometry\", \"items\": [{\"name\": \"Pythagorean identity\", \"f\": \"sin²θ + cos²θ = 1\", \"note\": \"har θ ke liye sach\", \"example\": \"θ = 30° → 0.25 + 0.75 = 1\", \"inputs\": [{\"id\": \"a\", \"label\": \"θ (°)\", \"value\": 30, \"min\": 0, \"max\": 90}], \"expr\": \"sind(a)^2+cosd(a)^2\", \"result\": \"Value\", \"decimals\": 2}, {\"name\": \"Height & distance\", \"f\": \"h = d × tan θ\"}]}, {\"name\": \"Algebra\", \"items\": [{\"name\": \"Quadratic roots\", \"f\": \"x = (−b ± √(b² − 4ac)) / 2a\"}]}]}")
    @Test fun uiMatch() = uiAnswer("Capitals match karwa", "Term pe tap karo, phir uska jodi.", "{\"type\": \"match\", \"title\": \"Countries ↔ Capitals\", \"pairs\": [{\"left\": \"France\", \"right\": \"Paris\"}, {\"left\": \"Japan\", \"right\": \"Tokyo\"}, {\"left\": \"Kenya\", \"right\": \"Nairobi\"}, {\"left\": \"Peru\", \"right\": \"Lima\"}]}")
    @Test fun uiOrder() = uiAnswer("Digestion ke steps order me", "Arrows se sahi order lagao, phir check karo.", "{\"type\": \"order\", \"title\": \"Digestion\", \"prompt\": \"Khana kahan kahan se guzarta hai?\", \"items\": [\"Mouth\", \"Oesophagus\", \"Stomach\", \"Small intestine\", \"Large intestine\"]}")
    @Test fun uiMindmap() = uiAnswer("Photosynthesis samjhao", "Ek nazar me poora picture. Branch pe tap karo.", "{\"type\": \"mindmap\", \"title\": \"Photosynthesis\", \"center\": \"Photosynthesis\", \"branches\": [{\"name\": \"Inputs\", \"detail\": \"plant kya leta hai\", \"children\": [\"CO₂\", \"Water\", \"Sunlight\"]}, {\"name\": \"Where\", \"detail\": \"chloroplast me\", \"children\": [\"Leaves\", \"Chlorophyll\"]}, {\"name\": \"Outputs\", \"detail\": \"kya banta hai\", \"children\": [\"Glucose\", \"O₂\"]}, {\"name\": \"Equation\", \"detail\": \"6CO₂ + 6H₂O → C₆H₁₂O₆ + 6O₂\"}]}")
    @Test fun uiFill() = uiAnswer("Cell biology fill in the blanks", "Option pe tap karo.", "{\"type\": \"fill\", \"title\": \"Cells\", \"items\": [{\"text\": \"The powerhouse of the cell is the ___.\", \"answer\": \"mitochondria\", \"options\": [\"nucleus\", \"mitochondria\", \"ribosome\"], \"explain\": \"Ye ATP banata hai.\"}, {\"text\": \"Plants make food by ___.\", \"answer\": \"photosynthesis\", \"options\": [\"respiration\", \"photosynthesis\", \"digestion\"]}]}")
    @Test fun uiBareJson() = bare("30 degree pe 20 m door se height?", "Chalo calculate karte hain:\n\n{\"type\":\"calculator\",\"title\":\"Height\",\"inputs\":[{\"id\":\"d\",\"label\":\"Distance (m)\",\"value\":20,\"min\":1,\"max\":100},{\"id\":\"a\",\"label\":\"Angle (°)\",\"value\":30,\"min\":1,\"max\":89}],\"outputs\":[{\"label\":\"Height\",\"expr\":\"d*tand(a)\",\"unit\":\" m\",\"decimals\":2}]}")
    private fun bare(q: String, text: String) { Chat.messages += Msg("u1", "user", q); Chat.messages += Msg("a1", "assistant", text); shot { ChatScreen() } }
    @Test fun browsing() {
        Chat.messages += Msg("u2", "user", "news.ycombinator.com pe jaake dekh abhi kya trending hai")
        Chat.messages += Msg(null, "assistant", "").also {
            it.streaming = true; it.startedAt = System.currentTimeMillis() - 6000
            it.steps += Step("s1", "Opening news.ycombinator.com", "done"); it.steps += Step("s2", "Clicking “new”", "run")
            it.pages += PageView("https://news.ycombinator.com/", "Hacker News", "", "open", "")
            it.pages += PageView("https://news.ycombinator.com/newest", "New Links | Hacker News", "", "click", "new")
        }
        shot { ChatScreen() }
    }
    @Test fun uiTable() = uiAnswer("Best phones under 30k", "Column pe tap karke sort karo.",
        """{"type":"table","title":"Phones under ₹30k","columns":["Phone","Price","Battery"],"rows":[["Nothing Phone 3a","₹24,999","5000"],["Pixel 9a","₹29,999","5100"],["OnePlus Nord 5","₹27,999","5200"]]}""")
    @Test fun uiForm() = uiAnswer("Trip plan bana do", "Bas thodi details chahiye.",
        """{"type":"form","title":"Trip details","fields":[{"id":"city","label":"Kahan jaana hai?","kind":"text","placeholder":"Goa"},{"id":"budget","label":"Budget","kind":"chips","options":["Low","Medium","Luxury"]}],"submit":"Plan banao","template":"Plan a trip to {city} on a {budget} budget"}""")
    @Test fun uiGame() {
        Chat.messages += Msg("u1", "user", "tic tac toe khelte h")
        Chat.messages += Msg("a1", "assistant", "Chal, tu X hai, pehli chaal teri.\n\n```json\n{ \"type\":\"tic-tac-toe\", \"title\":\"Tic-Tac-Toe\", \"player\":\"X\", \"board\":[[\"\",\"\"],[\"\",\"\"],[\"\",\"\"]] }\n```")
        shot { ChatScreen() }
    }
}
