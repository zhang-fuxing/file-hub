package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.service.FolderThumbnailService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class FolderThumbnailServiceTest {

    @TempDir
    Path tempDir;

    private FileHubProperties properties(boolean enabled, boolean recursive) {
        FileHubProperties properties = new FileHubProperties();
        properties.getThumbnail().getFolder().setEnabled(enabled);
        properties.getThumbnail().getFolder().setRecursive(recursive);
        return properties;
    }

    private void touch(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, "x");
    }

    @Test
    void disabledReturnsEmpty() throws IOException {
        Path root = Files.createDirectories(tempDir.resolve("root"));
        Path folder = Files.createDirectories(root.resolve("album"));
        touch(folder.resolve("a.jpg"));

        FolderThumbnailService service = new FolderThumbnailService(properties(false, true));
        assertThat(service.isEnabled()).isFalse();
        assertThat(service.findCoverImage(root, folder)).isEmpty();
    }

    @Test
    void picksFirstDirectImageByNaturalNameAndSkipsInternalDirectory() throws IOException {
        Path root = Files.createDirectories(tempDir.resolve("root"));
        Path folder = Files.createDirectories(root.resolve("album"));
        touch(folder.resolve("img10.jpg"));
        touch(folder.resolve("img2.png"));
        touch(folder.resolve("a.gif"));
        touch(folder.resolve(".file-hub/hidden.jpg"));
        touch(folder.resolve("readme.txt"));

        FolderThumbnailService service = new FolderThumbnailService(properties(true, true));
        Optional<Path> cover = service.findCoverImage(root, folder);
        assertThat(cover).contains(folder.resolve("a.gif"));
    }

    @Test
    void directImagesTakePrecedenceOverSubdirectories() throws IOException {
        Path root = Files.createDirectories(tempDir.resolve("root"));
        Path folder = Files.createDirectories(root.resolve("album"));
        touch(folder.resolve("album/cover.jpg"));
        touch(folder.resolve("album/sub/a.png"));
        touch(folder.resolve("album/sub2/b.png"));

        FolderThumbnailService service = new FolderThumbnailService(properties(true, true));
        assertThat(service.findCoverImage(root, folder)).contains(folder.resolve("album/cover.jpg"));
    }

    @Test
    void recursiveFlagControlsSubdirectorySearch() throws IOException {
        Path root = Files.createDirectories(tempDir.resolve("root"));
        Path folder = Files.createDirectories(root.resolve("album"));
        touch(folder.resolve("sub2/2.png"));
        touch(folder.resolve("sub10/10.png"));
        touch(folder.resolve("sub1/1.png"));
        touch(folder.resolve(".file-hub/hidden.png"));

        FolderThumbnailService nonRecursive = new FolderThumbnailService(properties(true, false));
        assertThat(nonRecursive.findCoverImage(root, folder)).isEmpty();

        FolderThumbnailService recursive = new FolderThumbnailService(properties(true, true));
        // 子目录按自然名称排序：sub1 -> 1.png；隐藏内部目录 .file-hub 被跳过
        assertThat(recursive.findCoverImage(root, folder)).contains(folder.resolve("sub1/1.png"));
    }

    @Test
    void returnsEmptyWhenFolderHasNoSupportedImage() throws IOException {
        Path root = Files.createDirectories(tempDir.resolve("root"));
        Path folder = Files.createDirectories(root.resolve("album"));
        touch(folder.resolve("dummy.webp"));
        touch(folder.resolve("note.txt"));

        FolderThumbnailService service = new FolderThumbnailService(properties(true, true));
        assertThat(service.findCoverImage(root, folder)).isEmpty();
    }
}
