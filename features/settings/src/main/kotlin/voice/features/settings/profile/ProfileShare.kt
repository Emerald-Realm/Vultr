package voice.features.settings.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File

internal fun createProfileImage(
    context: Context,
    state: ProfileViewState,
    period: PeriodSummary,
): File {
    val bitmap = Bitmap.createBitmap(840, 1348, Bitmap.Config.ARGB_8888)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

        fun text(
            value: String,
            x: Float,
            y: Float,
            size: Float,
            color: Int,
            bold: Boolean = false,
        ) {
            paint.textSize = size
            paint.color = color
            paint.typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
            canvas.drawText(value, x, y, paint)
        }
        val blue = Color.rgb(69, 124, 250)
        fun asset(name: String, bounds: RectF, gray: Boolean = false) {
            val source = context.assets.open(name).use { android.graphics.BitmapFactory.decodeStream(it) }
                ?: error("Missing sharing image asset")
            try {
                paint.colorFilter = if (gray) android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) }) else null
                canvas.drawBitmap(source, null, bounds, paint)
            } finally {
                paint.colorFilter = null
                source.recycle()
            }
        }
        val badgeWidth = 200f * .805f
        asset(voice.core.ui.badgeAsset(state.badge), RectF(420f - badgeWidth / 2, 80f, 420f + badgeWidth / 2, 280f), !state.badge.isEarned(state.lifetimeListenedMs))
        val tint = when (if (state.badge.ordinal in 3..4) 4 - state.badge.ordinal else state.badge.ordinal % 3) {
            0 -> Color.rgb(213, 70, 164)
            1 -> Color.rgb(22, 140, 195)
            else -> Color.rgb(245, 160, 25)
        }
        text(if (state.badge.isEarned(state.lifetimeListenedMs)) state.badge.title else "Your listening journey", 420f, 348f, 28f, tint)
        text(period.title, 420f, 442f, 48f, Color.BLACK, true)
        paint.color = Color.rgb(249, 250, 251)
        canvas.drawRoundRect(RectF(40f, 482f, 800f, 762f), 32f, 32f, paint)
        canvas.drawRoundRect(RectF(40f, 802f, 800f, 1044f), 32f, 32f, paint)
        text(state.completedBooks.toString(), 230f, 650f, 108f, blue, true)
        text("${state.level}/${state.nextLevel}", 610f, 650f, 64f, blue, true)
        text("Books Read", 230f, 710f, 24f, Color.DKGRAY)
        text("Listening Experience", 610f, 710f, 24f, Color.DKGRAY)
        text(period.hours.toString(), 230f, 945f, 80f, blue, true)
        text(period.minutes.toString(), 610f, 945f, 80f, blue, true)
        text("Hours", 230f, 1000f, 24f, Color.DKGRAY)
        text("Minutes", 610f, 1000f, 24f, Color.DKGRAY)
        asset("badges/share_mark.png", RectF(354.6f, 1084f, 485.4f, 1268f))
        val directory = File(context.filesDir, "shared-stats").apply { mkdirs() }
        directory.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
        val file = File.createTempFile("raven-listening-", ".png", directory)
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } catch (error: Exception) {
            file.delete()
            throw error
        }
        return file
    } finally {
        bitmap.recycle()
    }
}
