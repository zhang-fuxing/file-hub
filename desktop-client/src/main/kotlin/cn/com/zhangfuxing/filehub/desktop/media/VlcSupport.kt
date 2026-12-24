package cn.com.zhangfuxing.filehub.desktop.media

import java.io.File

/** 查找本机 / 随包携带的 libVLC，并配置 JNA 动态库搜索路径。 */
object VlcSupport {

    fun locateVlcHome(): String? {
        val candidates = LinkedHashSet<String>()
        System.getProperty("filehub.vlc.home")?.takeIf { it.isNotBlank() }?.let { candidates.add(it) }
        System.getenv("FILE_HUB_VLC_HOME")?.takeIf { it.isNotBlank() }?.let { candidates.add(it) }
        System.getenv("VLC_HOME")?.takeIf { it.isNotBlank() }?.let { candidates.add(it) }
        System.getProperty("jna.library.path")
            ?.split(File.pathSeparator)
            ?.filter { it.isNotBlank() }
            ?.forEach { candidates.add(it) }

        val appDir = System.getProperty("user.dir") ?: "."
        val os = System.getProperty("os.name", "").lowercase()
        if (os.contains("win")) {
            candidates.add("C:/Program Files/VideoLAN/VLC")
            candidates.add("C:/Program Files (x86)/VideoLAN/VLC")
        } else {
            candidates.add("/usr/lib/x86_64-linux-gnu")
            candidates.add("/usr/lib/aarch64-linux-gnu")
            candidates.add("/usr/lib64")
            candidates.add("/usr/lib")
        }
        candidates.add(File(appDir, "vlc").absolutePath)
        candidates.add(File(appDir, "..").resolve("vlc").normalize().absolutePath)
        candidates.add(File(System.getProperty("user.home") ?: ".", ".filehub/vlc").absolutePath)

        return candidates.firstOrNull { containsVlcLibrary(it) }
    }

    fun ensureLibraryPath(home: String) {
        val existing = System.getProperty("jna.library.path")
        val parts = (existing?.split(File.pathSeparator)?.filter { it.isNotBlank() } ?: emptyList()) + home
        System.setProperty("jna.library.path", parts.distinct().joinToString(File.pathSeparator))
    }

    fun containsVlcLibrary(dir: String): Boolean {
        val folder = File(dir)
        if (!folder.isDirectory) return false
        return folder.listFiles()?.any { file ->
            val name = file.name.lowercase()
            name == "libvlc.dll" || name.startsWith("libvlc.so") || name.startsWith("libvlc.dylib")
        } == true
    }
}
