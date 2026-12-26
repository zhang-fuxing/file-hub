package cn.com.zhangfuxing.filehub.util;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 文件类型分类与扩展名提取：供浏览排序、按类型筛选以及条目响应使用。
 * 分类键保持稳定英文标识，由各客户端映射为本地化显示文案。
 */
public final class FileTypes {

    public static final String DIRECTORY = "directory";
    public static final String IMAGE = "image";
    public static final String VIDEO = "video";
    public static final String AUDIO = "audio";
    public static final String DOCUMENT = "document";
    public static final String ARCHIVE = "archive";
    public static final String OTHER = "other";

    /** 筛选与排序使用的展示顺序：目录永远最先，其后按图片、视频、音频、文档、压缩包、其他。 */
    public static final List<String> ALL = List.of(DIRECTORY, IMAGE, VIDEO, AUDIO, DOCUMENT, ARCHIVE, OTHER);

    private static final Set<String> IMAGE_EXTENSIONS = Set.of(
            "jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "heif", "avif", "svg", "tif", "tiff", "ico");
    private static final Set<String> VIDEO_EXTENSIONS = Set.of(
            "mp4", "m4v", "mov", "mkv", "webm", "3gp", "avi", "flv", "ts", "m2ts", "mpg", "mpeg", "wmv", "rmvb",
            "vob", "ogv");
    private static final Set<String> AUDIO_EXTENSIONS = Set.of(
            "mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "opus", "ape", "mid", "midi", "amr");
    private static final Set<String> DOCUMENT_EXTENSIONS = Set.of(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "rtf", "csv", "odt", "ods", "odp",
            "epub", "mobi", "log", "json", "xml", "yaml", "yml", "html", "htm");
    private static final Set<String> ARCHIVE_EXTENSIONS = Set.of(
            "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "iso", "cab", "jar", "war");

    private static final Map<String, String> EXTENSION_TYPES = buildExtensionTypes();

    private FileTypes() {
    }

    private static Map<String, String> buildExtensionTypes() {
        java.util.HashMap<String, String> map = new java.util.HashMap<>();
        IMAGE_EXTENSIONS.forEach(ext -> map.put(ext, IMAGE));
        VIDEO_EXTENSIONS.forEach(ext -> map.put(ext, VIDEO));
        AUDIO_EXTENSIONS.forEach(ext -> map.put(ext, AUDIO));
        DOCUMENT_EXTENSIONS.forEach(ext -> map.put(ext, DOCUMENT));
        ARCHIVE_EXTENSIONS.forEach(ext -> map.put(ext, ARCHIVE));
        return Map.copyOf(map);
    }

    /**
     * 提取小写扩展名（不含点）；目录、无扩展名、以点开头且无其他点的隐藏文件返回空串。
     */
    public static String extension(String name) {
        if (name == null) {
            return "";
        }
        int index = name.lastIndexOf('.');
        if (index <= 0 || index == name.length() - 1) {
            return "";
        }
        return name.substring(index + 1).toLowerCase(Locale.ROOT);
    }

    public static String classify(String name, boolean directory) {
        if (directory) {
            return DIRECTORY;
        }
        String extension = extension(name);
        if (extension.isEmpty()) {
            return OTHER;
        }
        return EXTENSION_TYPES.getOrDefault(extension, OTHER);
    }

    public static boolean isValidFilter(String value) {
        return value != null && ALL.contains(value);
    }

    public static int sortRank(String fileType) {
        int index = ALL.indexOf(fileType);
        return index >= 0 ? index : ALL.size();
    }
}
