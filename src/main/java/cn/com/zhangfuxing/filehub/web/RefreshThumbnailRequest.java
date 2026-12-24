package cn.com.zhangfuxing.filehub.web;

/**
 * 重新抽取视频封面的请求体。
 * timeSeconds 为 null 表示自动选帧（约 1 秒处，失败回退首帧）；指定非负秒数则固定在该时间点抽帧。
 */
public record RefreshThumbnailRequest(String root, String path, Double timeSeconds) {
}