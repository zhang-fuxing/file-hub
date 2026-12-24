package cn.com.kingshine.filehub.exception;

public class InvalidDownloadRequestException extends RuntimeException {

    public InvalidDownloadRequestException(String message) {
        super(message);
    }
}