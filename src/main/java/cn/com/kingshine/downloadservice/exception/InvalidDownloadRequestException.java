package cn.com.kingshine.downloadservice.exception;

public class InvalidDownloadRequestException extends RuntimeException {

    public InvalidDownloadRequestException(String message) {
        super(message);
    }
}