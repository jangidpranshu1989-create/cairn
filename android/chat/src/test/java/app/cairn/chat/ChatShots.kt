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
        Chat.messages.clear(); Chat.live.clear(); Voice.open = false
    }

    private fun shot(dark: Boolean = true, c: @Composable () -> Unit) {
        Store.theme = if (dark) "dark" else "light"
        paparazzi.snapshot { ChatTheme { c() } }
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
    @Test fun conversation() { convo(); shot { ChatScreen() } }
    @Test fun conversationLight() { convo(); shot(false) { ChatScreen() } }

    @Test fun voiceListening() { Voice.mode = OrbMode.Listening; Voice.level = .6f; Voice.heard = "Aaj Kota mein mausam kaisa hai"; shot { VoiceScreen() } }
    @Test fun voiceSpeaking() { Voice.mode = OrbMode.Speaking; Voice.heard = "Aaj Kota mein mausam kaisa hai"; Voice.reply = "आज कोटा में धूप खिली है, करीब 27 डिग्री। शाम को हल्की ठंडक रहेगी, तो एक हल्की जैकेट रख लेना।"; shot { VoiceScreen() } }
    @Test fun voiceThinking() { Voice.mode = OrbMode.Thinking; Voice.heard = "Tell me a fun fact"; shot { VoiceScreen() } }
}
