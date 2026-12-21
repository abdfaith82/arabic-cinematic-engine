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
enum class AiProvider(val label: String, val defaultModel: String) {
    OPENROUTER("OpenRouter", "openai/gpt-4o-mini"),
    GEMINI("Gemini", "gemini-2.0-flash")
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

    /** One chat completion; returns assistant text. Blocking — call off main thread. */
    fun complete(provider: AiProvider, apiKey: String, model: String, prompt: String): String {
        return when (provider) {
            AiProvider.OPENROUTER -> {
                val body = JSONObject()
                    .put("model", model.ifBlank { provider.defaultModel })
                    .put(
                        "messages", JSONArray().put(
                            JSONObject().put("role", "user").put("content", prompt)
                        )
                    )
                val res = postJson(
                    "https://openrouter.ai/api/v1/chat/completions",
                    mapOf("Authorization" to "Bearer $apiKey"), body
                )
                res.optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content")?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalStateException("رد فارغ من OpenRouter")
            }
            AiProvider.GEMINI -> {
                val m = model.ifBlank { provider.defaultModel }
                val body = JSONObject().put(
                    "contents", JSONArray().put(
                        JSONObject().put(
                            "parts", JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                val res = postJson(
                    "https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent",
                    mapOf("x-goog-api-key" to apiKey), body
                )
                res.optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")
                    ?.optJSONObject(0)?.optString("text")?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalStateException("رد فارغ من Gemini")
            }
        }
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
