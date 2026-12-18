package app.kairo.agent

import org.json.JSONArray
import org.json.JSONObject

/** OpenAI-format tool schemas the model can call. Side effects only through propose_action (approval gate). */
object Tools {
    private fun fn(name: String, desc: String, props: JSONObject, required: List<String> = emptyList()) = JSONObject().put("type", "function").put("function",
        JSONObject().put("name", name).put("description", desc).put("parameters", JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(required))))
    private fun s(d: String) = JSONObject().put("type", "string").put("description", d)
    private fun n(d: String) = JSONObject().put("type", "number").put("description", d)
    private fun e(d: String, vararg v: String) = JSONObject().put("type", "string").put("description", d).put("enum", JSONArray(v.toList()))
    private fun arr(d: String, item: JSONObject) = JSONObject().put("type", "array").put("description", d).put("items", item)

    val webSearch = fn("web_search", "Live web search on this phone . Use for current facts, prices, news.", JSONObject().put("query", s("search query")), listOf("query"))
    val browse = fn("browse", "Use a real web page in the browser on this phone, with the user's own logins. Returns page text, links, buttons, fields and signals (login/otp/captcha/payment). " +
        "To type a saved login, use text {{cred_<site>.user}} or {{cred_<site>.pass}}; you never see the values. Never click a final button (pay, place order, send, delete, sign up, post): use propose_action.",
        JSONObject().put("action", e("what to do", "open", "click", "search", "back", "type", "scroll", "read")).put("url", s("for open")).put("target", s("button/link text for click"))
            .put("query", s("for the site's own search")).put("field", s("field label for type")).put("text", s("text to type")).put("submit", JSONObject().put("type", "boolean"))
            .put("direction", e("for scroll", "up", "down")), listOf("action"))
    val calendar = fn("calendar_events", "Read the user's calendar events (needs calendar access).", JSONObject().put("from_days", n("start, days from today (0 = today)")).put("days", n("how many days")))
    val remember = fn("remember", "Save a lasting fact about the user (shown as 'Yaad rakh liya' with Undo). Only facts the user would want kept.",
        JSONObject().put("category", e("group", "About", "Prefs", "People", "Routines")).put("text", s("the fact, short")), listOf("category", "text"))
    val makeDoc = fn("make_doc", "Save an editable output in Make: a doc, table, checklist or draft. Put [n] after every number that came from a source, n = index in sources (1-based).",
        JSONObject().put("kind", e("type", "Doc", "Table", "Checklist", "Draft")).put("title", s("title")).put("markdown", s("full markdown"))
            .put("sources", arr("sources used", JSONObject().put("type", "object").put("properties", JSONObject().put("url", s("url")).put("title", s("title"))))), listOf("kind", "title", "markdown"))
    val plan = fn("update_plan", "Tell the user in one short human sentence what you're doing now, and progress.", JSONObject().put("sentence", s("one sentence, user's language"))
        .put("steps_total", n("planned steps")).put("steps_done", n("steps done")).put("planned", arr("what you plan to do next (audit trail)", s("step"))), listOf("sentence"))
    val propose = fn("propose_action", "REQUIRED before anything that sends, orders, pays, signs, deletes, creates an account, posts publicly, adds to cart or saves a calendar event. " +
        "The user sees an approval sheet with every detail. Kairo never trades securities or makes bank-to-bank transfers. Payments are UPI only (the user's UPI app asks for the PIN).",
        JSONObject().put("kind", e("action", "SendMessage", "SendEmail", "PlaceOrder", "Pay", "Sign", "Delete", "CreateAccount", "PostPublic", "AddToCart", "CalendarCreate", "FinalClick"))
            .put("destination", s("site/app/merchant, e.g. blinkit.com, Gmail")).put("recipients", arr("every recipient: emails, phone numbers, names", s("recipient")))
            .put("content", s("message/email body or what will be posted")).put("subject", s("email subject"))
            .put("items", arr("cart items", JSONObject().put("type", "object").put("properties", JSONObject().put("name", s("item")).put("qty", n("quantity")).put("price", n("unit price ₹")))))
            .put("total", n("total ₹")).put("address", s("delivery address")).put("payment_method", s("e.g. UPI, Cash on delivery")).put("upi_vpa", s("payee UPI ID for Pay"))
            .put("upi_name", s("payee name")).put("button", s("for FinalClick: exact button text on the page")).put("when", s("for CalendarCreate: ISO start time")).put("minutes", n("event length")),
        listOf("kind"))
    val ask = fn("ask_user", "Hand off to the user when blocked: login, OTP, captcha, address, payment, permission or a choice. Never ask for passwords or OTPs in chat; this shows a secure card.",
        JSONObject().put("reason", e("why", "LoginRequired", "OtpRequired", "Captcha", "AddressNeeded", "PaymentNeeded", "PermissionNeeded", "AmbiguousChoice"))
            .put("site", s("domain")).put("question", s("short question")).put("why", s("why it's needed")).put("next", s("what happens after")).put("options", arr("choices", s("option"))), listOf("reason", "question"))
    val startTask = fn("start_task", "Start a background task for anything that takes several steps on websites or must keep running after the app closes (ordering, booking, comparing prices, filling forms).",
        JSONObject().put("title", s("short title")).put("request", s("the user's request, in their words")).put("cap", n("spending cap ₹ if the user gave one")), listOf("title", "request"))
    val newGoal = fn("add_goal", "Create a long-term goal Kairo works on in the background on a schedule (e.g. check electricity bill monthly, watch a price).",
        JSONObject().put("text", s("goal")).put("every_hours", n("how often, hours")), listOf("text"))

    val makeFile = fn("make_file", "Create a real file on the phone (PDF, DOCX or Markdown) from markdown, e.g. notes, an assignment or a report. It is also kept in Make. " +
        "Only say the file is ready after this tool answers 'File ready'. Put [n] after facts from sources.",
        JSONObject().put("format", e("file type", "pdf", "docx", "md")).put("title", s("title")).put("markdown", s("full markdown content"))
            .put("sources", arr("sources used", JSONObject().put("type", "object").put("properties", JSONObject().put("url", s("url")).put("title", s("title"))))), listOf("format", "title", "markdown"))
    val download = fn("download_file", "Download a public file (PDF paper, DOCX, PPTX, XLSX, CSV, TXT, image) from a direct https link into the phone, e.g. an arXiv or journal PDF found with web_search. " +
        "Max 30 MB. Use only links that are free to download; never bypass paywalls or logins.",
        JSONObject().put("url", s("direct https link to the file")).put("name", s("short file name")), listOf("url"))
    val chat: JSONArray get() = JSONArray(listOf(webSearch, browse, calendar, remember, makeDoc, makeFile, download, startTask, newGoal, propose))
    /** Research turns also get update_plan, so the plan shows up live. */
    val research: JSONArray get() = JSONArray(listOf(plan, webSearch, browse, calendar, remember, makeDoc, makeFile, download, startTask, propose))
    val run: JSONArray get() = JSONArray(listOf(plan, webSearch, browse, calendar, remember, makeDoc, makeFile, download, propose, ask))
}
