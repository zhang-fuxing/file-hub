package cn.com.zhangfuxing.filehub.exception;

public class DownloadLinkNotFoundException extends RuntimeException {

    public DownloadLinkNotFoundException(String message) {
        super(message);
    }
}