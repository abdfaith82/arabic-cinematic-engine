package com.abd.cinematicengine

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Optional BYOK layer (v1.2): Abd's own API key, encrypted on-device
 * with AndroidKeyStore AES-GCM, used only for script drafting /
 * translation via OpenRouter or Gemini documented HTTP APIs.
 * Offline engine is unaffected. Key never leaves the phone except to
 * the provider Abd chose; never exported with projects/backups.
 * NOT live-tested here (no key available in build environment).
 */
enum class AiProvider(val label: String, val defaultModel: String, val baseUrl: String) {
    OPENROUTER("OpenRouter (مجاني أولاً)", "", "https://openrouter.ai/api/v1"),
    GEMINI("Gemini", "gemini-2.0-flash", "https://generativelanguage.googleapis.com/v1beta"),
    GROQ("Groq (مجاني)", "", "https://api.groq.com/openai/v1")
}

object KeyVault {
    private const val ALIAS = "ace-byok-key"
    private const val PREFS = "byok"

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    fun save(context: Context, apiKey: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    fun load(context: Context): String? = try {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val iv = prefs.getString("iv", null) ?: return null
        val data = prefs.getString("data", null) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, secretKey(),
            GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))
        )
        String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
    } catch (e: Exception) { null }

    fun has(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains("data")

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    // v1.5: one encrypted key per provider (a Groq key is never sent to
    // Gemini). Legacy single-key storage still loads for OpenRouter/Gemini.
    fun save(context: Context, provider: AiProvider, apiKey: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("iv_" + provider.name,
                Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("data_" + provider.name, Base64.encodeToString(
                cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
            .apply()
    }
    fun load(context: Context, provider: AiProvider): String? = try {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val iv = prefs.getString("iv_" + provider.name, null)
        val data = prefs.getString("data_" + provider.name, null)
        if (iv == null || data == null) {
            if (provider == AiProvider.OPENROUTER || provider == AiProvider.GEMINI)
                load(context) else null
        } else {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(),
                GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
        }
    } catch (e: Exception) { null }
    fun has(context: Context, provider: AiProvider): Boolean = load(context, provider) != null
    fun clear(context: Context, provider: AiProvider) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("iv_" + provider.name).remove("data_" + provider.name).apply()
    }
    fun maskedHint(context: Context, provider: AiProvider): String {
        val key = load(context, provider) ?: return ""
        return if (key.length <= 4) "••••" else "••••" + key.takeLast(4)
    }

    /** Masked hint only, e.g. ••••ab12 — never the full key. */
    fun maskedHint(context: Context): String {
        val key = load(context) ?: return ""
        return if (key.length <= 4) "••••" else "••••" + key.takeLast(4)
    }
}

object AiScript {
    private fun postJson(url: String, headers: Map<String, String>, body: JSONObject): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 30000
            readTimeout = 90000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try {
                    JSONObject(text).optJSONObject("error")?.optString("message") ?: text.take(200)
                } catch (e: Exception) { text.take(200) }
                throw IllegalStateException("المزوّد رد بخطأ $code: $msg")
            }
            return JSONObject(text)
        } finally { conn.disconnect() }
    }

    private fun getJson(url: String, headers: Map<String, String>): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 20000; readTimeout = 30000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("المزوّد رد بخطأ $code")
            return JSONObject(text)
        } finally { conn.disconnect() }
    }

    /**
     * Fetch this key's models, FREE first. OpenRouter: pricing 0 only.
     * Gemini: generateContent-capable. Groq: account models
     * (free-tier keys only see free models). Blocking, off main thread.
     */
    fun fetchModels(provider: AiProvider, apiKey: String): List<String> {
        val out = ArrayList<String>()
        when (provider) {
            AiProvider.GEMINI -> {
                val res = getJson(provider.baseUrl + "/models?pageSize=100",
                    mapOf("x-goog-api-key" to apiKey))
                val arr = res.optJSONArray("models") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val methods = m.optJSONArray("supportedGenerationMethods")
                    var canGen = false
                    if (methods != null) for (j in 0 until methods.length())
                        if (methods.optString(j) == "generateContent") canGen = true
                    val name = m.optString("name").removePrefix("models/")
                    if (canGen && name.isNotBlank() && !name.contains("embedding"))
                        out.add(name)
                }
                out.sortWith(compareByDescending<String> { it.contains("flash") }
                    .thenByDescending { it })
            }
            else -> {
                val res = getJson(provider.baseUrl + "/models",
                    mapOf("Authorization" to "Bearer $apiKey"))
                val arr = res.optJSONArray("data") ?: JSONArray()
                val free = ArrayList<String>(); val paid = ArrayList<String>()
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val id = m.optString("id"); if (id.isBlank()) continue
                    if (provider == AiProvider.OPENROUTER) {
                        val pricing = m.optJSONObject("pricing")
                        val p = pricing?.optString("prompt")?.toDoubleOrNull() ?: -1.0
                        val c = pricing?.optString("completion")?.toDoubleOrNull() ?: -1.0
                        if (p == 0.0 && c == 0.0) free.add(id) else paid.add(id)
                    } else free.add(id)
                }
                // strongest-looking free first: larger parameter hints first
                fun score(id: String): Int {
                    val m = Regex("(\\d+)b").find(id.lowercase())
                    return m?.groupValues?.get(1)?.toIntOrNull() ?: 0
                }
                out.addAll(free.sortedByDescending { score(it) })
                out.addAll(paid.sortedByDescending { score(it) })
            }
        }
        if (out.isEmpty()) throw IllegalStateException(
            "ما لقينا نماذج لهالمفتاح — تأكد من المفتاح والمزوّد.")
        return out
    }

    /** One chat completion; returns assistant text. Blocking — call off main thread. */
    fun complete(provider: AiProvider, apiKey: String, model: String, prompt: String): String {
        return when (provider) {
            AiProvider.GEMINI -> {
                val m = model.ifBlank { provider.defaultModel }
                val body = JSONObject().put(
                    "contents", JSONArray().put(
                        JSONObject().put(
                            "parts", JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                ).put("generationConfig", JSONObject()
                    .put("temperature", 0.85).put("maxOutputTokens", 4096))
                val res = postJson(
                    provider.baseUrl + "/models/$m:generateContent",
                    mapOf("x-goog-api-key" to apiKey), body
                )
                res.optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")
                    ?.optJSONObject(0)?.optString("text")?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalStateException("رد فارغ من Gemini")
            }
            else -> {
                if (model.isBlank()) throw IllegalStateException(
                    "اختر نموذجاً مجانياً أولاً من زر «اجلب النماذج المجانية».")
                val body = JSONObject()
                    .put("model", model)
                    .put("temperature", 0.85).put("max_tokens", 4096)
                    .put("messages", JSONArray().put(
                        JSONObject().put("role", "user").put("content", prompt)))
                val res = postJson(provider.baseUrl + "/chat/completions",
                    mapOf("Authorization" to "Bearer $apiKey"), body)
                res.optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content")?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalStateException("رد فارغ من ${provider.label}")
            }
        }
    }

    /**
     * Structured story with validation + one repair retry: if the first
     * reply is not usable JSON, ask the same model to fix it once.
     */
    fun story(provider: AiProvider, apiKey: String, model: String,
              idea: String, genre: String, audience: String,
              dialect: String, seconds: Int): StoryDraft {
        val label = "أونلاين بمفتاحك: ${provider.label} / $model"
        val first = complete(provider, apiKey, model,
            StoryJson.prompt(idea, genre, audience, dialect, seconds))
        StoryJson.parseDraft(first, label)?.let { return it }
        val repair = complete(provider, apiKey, model,
            "الرد التالي كان يجب أن يكون JSON قصة صالحاً لكنه مكسور. " +
                "أعد كتابته JSON صالحاً فقط بنفس الصيغة والمحتوى، بلا شرح:\n" +
                first.take(6000))
        return StoryJson.parseDraft(repair, label)
            ?: throw IllegalStateException(
                "النموذج ما أعطى قصة منظمة صالحة حتى بعد الإصلاح — " +
                    "جرّب نموذجاً مجانياً أقوى أو القوالب الذكية.")
    }

    fun draftPrompt(idea: String, seconds: Int): String =
        "اكتب نص تعليق صوتي عربي باللهجة الشامية الخفيفة لفيديو وثائقي قصير " +
            "مدته نحو $seconds ثانية عن: $idea\n" +
            "القواعد: جملة واحدة بكل سطر، 6 إلى 9 جمل، بلا عناوين وبلا ترقيم وبلا شرح، " +
            "حقائق دقيقة فقط ولا تخترع أرقاماً."

    fun translatePrompt(script: String, target: String): String =
        "ترجم نص التعليق التالي إلى $target مع الحفاظ على جملة واحدة بكل سطر " +
            "ونفس عدد الأسطر، وبلا أي شرح إضافي:\n$script"
}
