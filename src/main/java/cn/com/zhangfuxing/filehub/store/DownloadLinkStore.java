package cn.com.zhangfuxing.filehub.store;

import cn.com.zhangfuxing.filehub.domain.DownloadLink;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 下载链接映射记录存储。
 */
public interface DownloadLinkStore {

    /**
     * 短码不存在时保存并返回 true；短码已存在返回 false。
     */
    boolean saveIfAbsent(DownloadLink link);

    Optional<DownloadLink> find(String code);

    /**
     * 列出全部下载链接映射（管理页面查看/撤销分享使用），按创建时间倒序。
     */
    List<DownloadLink> findAll();

    boolean delete(String code);

    /**
     * 删除指定共享目录下的全部下载链接映射，返回删除条数。
     */
    int deleteByRoot(String root);

    /**
     * 删除 expireAt <= now 的记录，返回删除条数。Redis 依赖 key TTL，可返回 0。
     */
    int deleteExpired(Instant now);
}