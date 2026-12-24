package cn.com.zhangfuxing.filehub.web;

/**
 * 视频封面元数据响应。frameTimeSeconds 为 null 表示旧版元数据没有记录抽帧时间；
 * customTime=true 表示该封面由用户指定时间抽取，源视频变化后也会沿用该时间重抽。
 */
public record ThumbnailInfoResponse(String status,
                                    int width,
                                    int height,
                                    Double frameTimeSeconds,
                                    boolean customTime,
                                    long generatedAt) {
}