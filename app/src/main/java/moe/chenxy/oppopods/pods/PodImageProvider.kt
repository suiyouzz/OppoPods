package moe.chenxy.oppopods.pods

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor

/**
 * 只读供图 Provider：让被 hook 的系统进程（com.android.bluetooth / SystemUI）能读取
 * 用户自定义或欢律在线耳机素材。URI: content://moe.chenxy.oppopods.assets/<slotKey>。
 * 只暴露 [PodImageSlot] 里的已知槽位，未设置的槽位返回 null 由调用方回退内置资源。
 */
class PodImageProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        if (uri.pathSegments.firstOrNull() == "popup") {
            val uid = android.os.Binder.getCallingUid()
            if (uid != android.os.Process.myUid() && uid != ctx.packageManager.getPackageUid("com.xiaomi.bluetooth", 0)) return null
            val parts = uri.pathSegments
            if (parts.size != 4 || !parts[1].matches(Regex("[0-9A-F]{6}"))) return null
            val pid = parts[1]
            val color = parts[2].toIntOrNull() ?: return null
            val key = if (color in 0..255) OfficialArtworkStore.Key(pid, color) else {
                OfficialArtworkStore.currentKey(ctx)?.takeIf { it.productId == pid } ?: run {
                    val root = OfficialArtworkStore.imagesDirectory(ctx, OfficialArtworkStore.Key(pid, 0)).parentFile
                    val only = root?.listFiles()?.filter { it.isDirectory && it.name.startsWith("${pid}_") }?.singleOrNull() ?: return null
                    OfficialArtworkStore.Key(pid, only.name.substringAfter('_').toIntOrNull() ?: return null)
                }
            }
            val file = when (parts[3]) {
                "animated_model" -> java.io.File(OfficialArtworkStore.modelsDirectory(ctx, key), "model.bin")
                "left", "right", "box", "detail" -> java.io.File(OfficialArtworkStore.imagesDirectory(ctx, key), parts[3] + ".png")
                else -> return null
            }
            if (!file.isFile || file.length() !in 1L..33554432L) return null
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        val file = PodImageStore.resolve(ctx, uri) ?: return null
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = null

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?
    ): Int = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
