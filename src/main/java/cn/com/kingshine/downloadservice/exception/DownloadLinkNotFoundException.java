package cn.com.kingshine.downloadservice.exception;

public class DownloadLinkNotFoundException extends RuntimeException {

    public DownloadLinkNotFoundException(String message) {
        super(message);
    }
}