package chat.stoat.core.designsystem.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation
import java.security.MessageDigest

/** Fills the space with the top of a picture, where Glide's own crop takes the middle. */
internal object TopCrop : BitmapTransformation() {
    private const val ID = "chat.stoat.TopCrop.1"

    override fun transform(pool: BitmapPool, toTransform: Bitmap, outWidth: Int, outHeight: Int): Bitmap {
        if (toTransform.width == outWidth && toTransform.height == outHeight) return toTransform
        val scale = maxOf(outWidth / toTransform.width.toFloat(), outHeight / toTransform.height.toFloat())
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((outWidth - toTransform.width * scale) / 2, 0f)
        }
        val cropped = pool.get(outWidth, outHeight, toTransform.config ?: Bitmap.Config.ARGB_8888)
        cropped.setHasAlpha(toTransform.hasAlpha())
        Canvas(cropped).drawBitmap(toTransform, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
        return cropped
    }

    override fun updateDiskCacheKey(messageDigest: MessageDigest) = messageDigest.update(ID.toByteArray())
}
