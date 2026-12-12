package com.marinos33.ytplaylistsync.ui.playlist

import android.graphics.Bitmap
import com.squareup.picasso.Transformation

/** YouTube's 4:3 thumbnails hold a 16:9 picture between two black bars. Keep the square in the middle of it. */
object WithoutBars : Transformation {
    override fun key() = "withoutBars"

    override fun transform(source: Bitmap): Bitmap {
        val side = minOf(source.width, source.height, source.width * 9 / 16)
        val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
        if (square != source) source.recycle()
        return square
    }
}
