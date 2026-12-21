package com.abd.cinematicengine

import android.content.Context
import android.graphics.Typeface

/**
 * Bundled Arabic fonts (Noto family, SIL Open Font License 1.1;
 * licence text in assets/licenses/OFL-1.1.txt). Loaded once from
 * assets; any failure falls back to the phone system font.
 */
object Fonts {
    private val cache = HashMap<FontKind, Typeface>()
    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        // warm the default so first frame already uses it
        typeface(FontKind.KUFI)
    }

    fun typeface(kind: FontKind): Typeface {
        if (kind == FontKind.SYSTEM || kind.asset == null) {
            return Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        cache[kind]?.let { return it }
        val ctx = appContext ?: return Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val tf = try {
            Typeface.createFromAsset(ctx.assets, kind.asset)
        } catch (e: Exception) {
            Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        cache[kind] = tf
        return tf
    }
}
