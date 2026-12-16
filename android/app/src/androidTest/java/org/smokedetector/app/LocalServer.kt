package org.smokedetector.app

import android.os.SystemClock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The local development server (`make serve`) as the tests use it beside the app: accounts, and what the other side of
 * a friendship or a duel does. The mails are read from the mail catcher; something on the computer must send them while
 * the tests run (`make mail`, see the README).
 *
 * The server takes 5 registrations an hour from one address and 30 social actions a day from one account, so the tests
 * share two accounts that stay ([ANN] and [BEN]) and make a new one only where that is what is tested.
 */
object LocalServer {
    private const val API = "http://10.0.2.2:8080/api/v1"
    private const val MAILS = "http://10.0.2.2:8025/api/v1"
    const val PASSWORD = "correct-horse-battery"

    data class Person(val email: String, val name: String)

    val ANN = Person("android-ann@example.org", "Ann Droid")
    val BEN = Person("android-ben@example.org", "Ben Droid")

    class Problem(val status: Int, val body: String) : Exception("$status $body")

    /** A signed-in account, through the API. */
    class Signed(val token: String) {
        fun get(path: String) = call("GET", path, null, token)
        fun post(path: String, body: JSONObject = JSONObject()) = call("POST", path, body, token)
        val id: String get() = get("/me").getString("id")
        val inviteCode: String get() = get("/me/invite").getString("code")

        /** The account's language: "en" or "de". */
        fun speak(locale: String) = call("PATCH", "/me", JSONObject().put("locale", locale), token)
    }

    /** [person] signed in, with a plan, speaking English; registered and confirmed first when the server is new. */
    fun signedIn(person: Person): Signed {
        val signed = try {
            logIn(person.email)
        } catch (e: Problem) {
            // 401: nobody of that name yet. Anything else (the limit of logins) is a problem of its own.
            if (e.status != 401) throw e
            register(person)
            confirm(person.email)
            logIn(person.email)
        }
        if (!signed.get("/me").getBoolean("onboardingComplete")) {
            call("PUT", "/me/plan", JSONObject("""{"startingBaseline":15,"goalMode":"reduce","target":5,"taperSpeed":"normal","defaultProduct":"cigarette"}"""), signed.token)
        }
        signed.speak("en")
        return signed
    }

    fun logIn(email: String): Signed =
        Signed(call("POST", "/auth/login", JSONObject().put("email", email).put("password", PASSWORD).put("refreshIn", "body")).getString("accessToken"))

    private fun register(person: Person) {
        val yes = JSONObject("""{"accepted":true,"version":"draft-2"}""")
        call(
            "POST", "/auth/register",
            JSONObject().put("email", person.email).put("password", PASSWORD).put("displayName", person.name)
                .put("avatar", "avatar-02").put("locale", "en").put("timeZone", "Europe/Vienna")
                .put("consents", JSONObject().put("age18", yes).put("art9", yes).put("privacy", yes)),
        )
    }

    /** Waits for the confirmation mail of [email] and confirms the address with its link, as the web page would. */
    fun confirm(email: String) {
        val until = SystemClock.elapsedRealtime() + 90_000
        while (SystemClock.elapsedRealtime() < until) {
            val token = confirmationToken(email)
            if (token != null) {
                call("POST", "/auth/verify-email", JSONObject().put("token", token).put("password", PASSWORD).put("refreshIn", "body"))
                return
            }
            SystemClock.sleep(1_000)
        }
        error("No confirmation mail for $email came: does something send the mails (make mail)?")
    }

    private fun confirmationToken(email: String): String? {
        val mails = request("GET", "$MAILS/messages?limit=200").getJSONArray("messages")
        for (at in 0 until mails.length()) {
            val mail = mails.getJSONObject(at)
            if (mail.getJSONArray("To").getJSONObject(0).getString("Address") != email) continue
            val text = request("GET", "$MAILS/message/${mail.getString("ID")}").getString("Text")
            Regex("verify-email\\S*?token=([\\w-]+)").find(text)?.let { return it.groupValues[1] }
        }
        return null
    }

    /** Ends every friendship, request and block between the two, so that a test starts with two strangers. */
    fun strangers(one: Signed, other: Signed) {
        for ((me, you) in listOf(one to other.id, other to one.id)) {
            val them = JSONObject().put("userId", you)
            for (path in listOf("/friends/remove", "/friends/requests/withdraw", "/friends/requests/decline", "/friends/unblock")) {
                try {
                    me.post(path, them)
                } catch (_: Problem) {
                    // There was none.
                }
            }
        }
    }

    fun friends(one: Signed, other: Signed) {
        strangers(one, other)
        one.post("/friends/requests", JSONObject().put("code", other.inviteCode))
        other.post("/friends/requests/accept", JSONObject().put("userId", one.id))
    }

    private fun call(method: String, path: String, body: JSONObject?, token: String? = null) = request(method, API + path, body, token)

    private fun request(method: String, url: String, body: JSONObject? = null, token: String? = null): JSONObject {
        val http = URL(url).openConnection() as HttpURLConnection
        try {
            http.requestMethod = method
            http.connectTimeout = 10_000
            http.readTimeout = 20_000
            if (token != null) http.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                http.setRequestProperty("Content-Type", "application/json")
                http.doOutput = true
                http.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = http.responseCode
            val text = (if (status < 400) http.inputStream else http.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            if (status >= 400) throw Problem(status, text)
            return if (text.trimStart().startsWith("{")) JSONObject(text) else JSONObject()
        } finally {
            http.disconnect()
        }
    }
}
