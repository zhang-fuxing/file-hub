package cn.com.kingshine.filehub.exception;

public class DownloadLinkNotFoundException extends RuntimeException {

    public DownloadLinkNotFoundException(String message) {
        super(message);
    }
}