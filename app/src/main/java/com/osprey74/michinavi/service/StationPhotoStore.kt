package com.osprey74.michinavi.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import kotlin.math.max

/**
 * フォトアルバムの保存・読み込み・削除を管理するサービス。
 *
 * 写真は `{filesDir}/{baseDir}/{itemId}/photo_{1-3}.jpg` に保存される。
 * ファイルパスが固定のため DB 不要 — ファイル存在チェックのみで管理する。
 */
class StationPhotoStore(private val context: Context, private val baseDir: String = "Albums") {

    companion object {
        const val MAX_PHOTOS = 3
        private const val MAX_DIMENSION = 1024
        private const val JPEG_QUALITY = 72
    }

    // -- Paths --

    private fun albumDirectory(stationId: String): File =
        File(context.filesDir, "$baseDir/$stationId")

    private fun photoFile(slot: Int, stationId: String): File =
        File(albumDirectory(stationId), "photo_${slot + 1}.jpg")

    // -- Public API --

    /** 指定 stationId の写真を3スロット分返す（空スロットは null） */
    fun loadPhotos(stationId: String): List<Bitmap?> =
        (0 until MAX_PHOTOS).map { slot ->
            val file = photoFile(slot, stationId)
            if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
        }

    /** content:// URI から画像を読み込み、リサイズして指定スロットに保存する */
    fun savePhoto(uri: Uri, slot: Int, stationId: String) {
        val dir = albumDirectory(stationId)
        dir.mkdirs()

        val original = decodeSampled(uri) ?: return

        val resized = resizeBitmap(original)
        photoFile(slot, stationId).outputStream().use { out ->
            resized.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
        if (resized !== original) resized.recycle()
        original.recycle()
        BackupScheduler.schedule(context)
    }

    /** 指定スロットの写真ファイルを削除する */
    fun deletePhoto(slot: Int, stationId: String) {
        photoFile(slot, stationId).delete()
        BackupScheduler.schedule(context)
    }

    // -- Decode helpers --

    /**
     * MAX_DIMENSION を下回らない範囲まで間引いてデコードする。
     *
     * 端末カメラの原寸画像（例: 4000x3000）をそのまま展開すると ARGB_8888 で
     * 約 48MB を一時確保することになり、低メモリ端末で OOM する。
     * 寸法だけを読む 1 パス目で inSampleSize を決め、2 パス目で実データを読む。
     */
    private fun decodeSampled(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }
    }

    /** 長辺が MAX_DIMENSION を下回らない範囲で最大の 2 の冪を返す */
    private fun calculateInSampleSize(width: Int, height: Int): Int {
        var longest = max(width, height)
        var sample = 1
        while (longest / 2 >= MAX_DIMENSION) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    // -- Resize helper --

    private fun resizeBitmap(bitmap: Bitmap): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= MAX_DIMENSION) return bitmap
        val scale = MAX_DIMENSION.toFloat() / longest
        val newW = (bitmap.width * scale).toInt()
        val newH = (bitmap.height * scale).toInt()
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}
