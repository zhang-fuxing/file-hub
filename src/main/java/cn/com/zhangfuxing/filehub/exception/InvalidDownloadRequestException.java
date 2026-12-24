package cn.com.zhangfuxing.filehub.exception;

public class InvalidDownloadRequestException extends RuntimeException {

    public InvalidDownloadRequestException(String message) {
        super(message);
    }
}