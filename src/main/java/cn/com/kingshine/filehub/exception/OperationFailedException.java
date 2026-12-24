package cn.com.kingshine.filehub.exception;

public class OperationFailedException extends RuntimeException {

    public OperationFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}